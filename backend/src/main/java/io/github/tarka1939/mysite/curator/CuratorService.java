package io.github.tarka1939.mysite.curator;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.event.EventListener;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClientException;

import com.anthropic.errors.AnthropicException;

import io.github.tarka1939.mysite.InvalidProposalException;
import io.github.tarka1939.mysite.RateLimitExceededException;
import io.github.tarka1939.mysite.ResourceNotFoundException;
import io.github.tarka1939.mysite.about.AboutPageService;
import io.github.tarka1939.mysite.githubsync.GithubProjectSyncedEvent;
import io.github.tarka1939.mysite.githubsync.GithubSyncPolicy;
import io.github.tarka1939.mysite.project.LinkDto;
import io.github.tarka1939.mysite.project.ProjectResponse;
import io.github.tarka1939.mysite.project.ProjectService;
import io.github.tarka1939.mysite.project.TagResponse;
import io.github.tarka1939.mysite.project.TagService;
import io.github.tarka1939.mysite.proposal.ProposalContent;
import io.github.tarka1939.mysite.proposal.ProposalService;
import io.github.tarka1939.mysite.proposal.ProposalSubmission;
import io.github.tarka1939.mysite.proposal.ProposedProject;

import jakarta.validation.ConstraintViolationException;

/**
 * Queues a project when its repository changes, and later runs the queue: README in, proposal out.
 *
 * <p>Queued rather than run at once, so that a push corrected minutes later is read once and in its
 * final form, and so that the wait survives a restart.
 */
@Component
@ConditionalOnCuratorEnabled
class CuratorService {

    private static final Logger log = LoggerFactory.getLogger(CuratorService.class);

    static final String SOURCE = "curator";
    /** How long a repository has to have been quiet. */
    static final Duration QUIET = Duration.ofMinutes(15);
    /** At most one run per project in this time. With the sync allowlist, it is what bounds the bill. */
    static final Duration INTERVAL = Duration.ofDays(1);
    static final int MAX_ATTEMPTS = 3;
    private static final int MAX_REASON = 500;
    private static final int MAX_LISTED = 50;

    private final CuratorTaskStore tasks;
    private final GithubReadmeClient readmes;
    private final ClaudeCurator claude;
    private final GithubSyncPolicy syncPolicy;
    private final ProposalService proposals;
    private final ProjectService projects;
    private final TagService tags;
    private final AboutPageService about;
    private final Clock clock;

    @Autowired
    CuratorService(
        CuratorTaskStore tasks, GithubReadmeClient readmes, ClaudeCurator claude,
        ObjectProvider<GithubSyncPolicy> syncPolicy, ObjectProvider<ProposalService> proposals,
        ProjectService projects, TagService tags, AboutPageService about
    ) {
        this(tasks, readmes, claude,
            required(syncPolicy, "app.github-sync.enabled (GITHUB_SYNC_ENABLED)"),
            required(proposals, "app.proposals.enabled (PROPOSALS_ENABLED)"),
            projects, tags, about, Clock.systemUTC());
    }

    CuratorService(
        CuratorTaskStore tasks, GithubReadmeClient readmes, ClaudeCurator claude, GithubSyncPolicy syncPolicy,
        ProposalService proposals, ProjectService projects, TagService tags, AboutPageService about, Clock clock
    ) {
        this.tasks = tasks;
        this.readmes = readmes;
        this.claude = claude;
        this.syncPolicy = syncPolicy;
        this.proposals = proposals;
        this.projects = projects;
        this.tags = tags;
        this.about = about;
        this.clock = clock;
    }

    /** The features this one stands on. Without the first it would never run, without the second it has no output. */
    private static <T> T required(ObjectProvider<T> feature, String setting) {
        T bean = feature.getIfAvailable();
        if (bean == null) {
            throw new IllegalStateException(
                "app.curator.enabled is true but " + setting + " is not. The curator needs both GitHub sync"
                    + " and the review inbox. Switch it on, or set app.curator.enabled=false.");
        }
        return bean;
    }

    /** Runs inside the webhook's request, so it only writes a row, and its failure is not the sync's. */
    @EventListener
    void onProjectSynced(GithubProjectSyncedEvent event) {
        if (!event.publicRepository() || !event.readmeMayHaveChanged()) {
            return;
        }
        try {
            tasks.request(event.projectId(), clock.instant().plus(QUIET), INTERVAL);
        } catch (RuntimeException e) {
            log.error("Could not queue project {} for the curator", event.projectId(), e);
        }
    }

    @Scheduled(initialDelay = 1, fixedDelay = 5, timeUnit = TimeUnit.MINUTES)
    void runDue() {
        // Ends, because a task that is taken is not due again before tomorrow.
        for (Optional<CuratorTaskStore.Task> task = tasks.takeDue(clock.instant()); task.isPresent();
            task = tasks.takeDue(clock.instant())) {
            run(task.get());
        }
    }

    private void run(CuratorTaskStore.Task task) {
        UUID id = task.projectId();
        try {
            curate(projects.getProject(id));
        } catch (ResourceNotFoundException e) {
            log.info("Curator skipped project {}: it was deleted", id);
        } catch (CuratorException e) {
            if (e.isWorthRetrying()) {
                retryLater(task, e.getMessage());
            } else {
                log.warn("Curator gave up on project {}: {}", id, e.getMessage());
            }
        } catch (AnthropicException | RestClientException e) {
            retryLater(task, e.getClass().getSimpleName() + ": " + e.getMessage());
        } catch (RuntimeException e) {
            log.error("Curator failed on project {}", id, e);
            retryLater(task, e.getClass().getSimpleName());
        }
    }

    private void retryLater(CuratorTaskStore.Task task, String why) {
        if (task.attempts() >= MAX_ATTEMPTS) {
            log.error("Curator gave up on project {} after {} tries, until its repository changes again. {}",
                task.projectId(), task.attempts(), why);
            return;
        }
        log.warn("Curator will try project {} again tomorrow. {}", task.projectId(), why);
        tasks.retry(task.projectId(), clock.instant().plus(INTERVAL));
    }

    private void curate(ProjectResponse project) {
        String repository = project.repoFullName();
        // Asked again here: the allowlist or the project's repository can have changed since it was queued.
        if (!syncPolicy.isSynced(repository)) {
            log.info("Curator skipped project {}: its repository is not on the sync allowlist", project.id());
            return;
        }
        Optional<String> readme = readmes.read(repository);
        if (readme.isEmpty()) {
            log.info("Curator skipped project {}: no public README to read", project.id());
            return;
        }

        String aboutPage = project.published() ? about.get().body() : null;
        CuratorDraft draft = claude.draft(new CuratorInput(
            repository, readme.get(), describe(project),
            tags.listTags().stream().map(TagResponse::name).toList(),
            projects.listPublishedProjects(PageRequest.of(0, MAX_LISTED), List.of()).content().stream()
                .map(p -> new CuratorInput.PublishedProject(path(p), p.title(), p.featured()))
                .toList(),
            aboutPage));

        // Read again: the owner can have edited the site during the call. A proposal records the text it
        // is filed against, so one built from older text would undo that edit and not look stale.
        ProjectResponse now = projects.getProject(project.id());
        if (!repository.equals(now.repoFullName())
            || draft.project() != null && !describe(now).equals(describe(project))) {
            throw new CuratorException("The project was edited while Claude was drafting", true);
        }
        if (draft.project() != null) {
            submit(now, draft.project().reason(), now.id(),
                new ProposalContent(changes(now, draft.project(), readme.get()), null));
        }
        if (draft.about() != null && aboutPage != null && now.published()) {
            // The passage goes into the page as it is now, so an edit elsewhere on it is kept.
            edited(about.get().body(), draft.about(), repositoryUrl(now), readme.get()).ifPresent(
                body -> submit(now, draft.about().reason(), null, new ProposalContent(null, body)));
        }
        if (draft.project() == null && draft.about() == null) {
            log.info("Curator found nothing to change for project {}", project.id());
        }
    }

    private void submit(ProjectResponse project, String reason, UUID projectId, ProposalContent content) {
        try {
            UUID id = proposals.submit(new ProposalSubmission(SOURCE, reasonLine(project, reason), projectId, content)).id();
            log.info("Curator filed proposal {} for project {}", id, project.id());
        } catch (InvalidProposalException | ConstraintViolationException | RateLimitExceededException e) {
            // The class alone: a violation's message can quote the text.
            log.warn("Curator's draft for project {} was refused: {}", project.id(), e.getClass().getSimpleName());
        }
    }

    private static String reasonLine(ProjectResponse project, String reason) {
        String line = plainDashes(reason == null || reason.isBlank()
            ? "The repository of " + project.title() + " changed." : reason.strip());
        return line.length() <= MAX_REASON ? line : line.substring(0, MAX_REASON - 3) + "...";
    }

    private static CuratorInput.CurrentProject describe(ProjectResponse project) {
        return new CuratorInput.CurrentProject(
            path(project), project.title(), project.description(),
            project.tags().stream().map(TagResponse::name).toList(), links(project),
            project.featured(), project.published());
    }

    private static String path(ProjectResponse project) {
        return "/projects/" + project.id();
    }

    private static List<LinkDto> links(ProjectResponse project) {
        return project.links().stream().map(link -> new LinkDto(link.label(), link.url())).toList();
    }

    /**
     * Only what differs from the site, and null elsewhere. A proposal goes stale when a field it names
     * is edited, so naming one it does not change would block an approval for nothing.
     */
    private static ProposedProject changes(ProjectResponse project, CuratorDraft.ProjectText draft, String readme) {
        List<LinkDto> current = links(project);
        List<LinkDto> links = draft.links().stream()
            .map(link -> new LinkDto(plainDashes(link.label()), link.url()))
            .toList();
        String description = plainDashes(draft.description());
        KnownAddresses known = new KnownAddresses(repositoryUrl(project), readme,
            current.stream().map(LinkDto::url).collect(Collectors.joining("\n", "", "\n")) + project.description());
        // The field stays as it is, rather than losing the one link: a link Claude only misspelled
        // would otherwise be proposed for removal, with nothing to say why.
        if (!known.areAll(links)) {
            log.warn("Curator left the links of project {} alone: the draft has an unknown address", project.id());
            links = current;
        }
        if (!known.areAllIn(description)) {
            log.warn("Curator left the description of project {} alone: the draft has an unknown address", project.id());
            description = project.description();
        }
        List<String> newTags = draft.tags().stream().map(CuratorService::lower).distinct().toList();
        Set<String> currentTags = project.tags().stream().map(tag -> lower(tag.name())).collect(Collectors.toSet());

        return new ProposedProject(
            unlessSame(plainDashes(draft.title()), project.title()),
            unlessSame(description, project.description()),
            unlessSame(links, current),
            null,
            new HashSet<>(newTags).equals(currentTags) ? null : newTags,
            null,
            null,
            unlessSame(draft.featured(), project.featured()),
            null);
    }

    private static String repositoryUrl(ProjectResponse project) {
        return "https://github.com/" + project.repoFullName();
    }

    private static Optional<String> edited(String page, CuratorDraft.AboutEdit edit, String repositoryUrl, String readme) {
        int at = edit.find().isBlank() ? -1 : page.indexOf(edit.find());
        if (at < 0 || page.indexOf(edit.find(), at + 1) >= 0) {
            log.warn("Curator dropped an About page edit: its passage does not occur exactly once");
            return Optional.empty();
        }
        String body = page.substring(0, at) + plainDashes(edit.replace()) + page.substring(at + edit.find().length());
        // The whole page and not the replacement alone, which could complete a link begun outside it.
        if (!new KnownAddresses(repositoryUrl, readme, page).areAllIn(body)) {
            log.warn("Curator dropped an About page edit: it has an unknown address");
            return Optional.empty();
        }
        return Optional.of(body);
    }

    /** The owner's rule for the site's text (CLAUDE.md, "No typographic dashes"), held here as well as asked for. */
    static String plainDashes(String text) {
        return text.replaceAll("\\h*[\\u2014\\u2015]\\h*", " - ").replaceAll("[\\u2010-\\u2013\\u2212]", "-");
    }

    private static String lower(String text) {
        return text.toLowerCase(Locale.ROOT);
    }

    private static <T> T unlessSame(T proposed, T current) {
        return proposed.equals(current) ? null : proposed;
    }
}
