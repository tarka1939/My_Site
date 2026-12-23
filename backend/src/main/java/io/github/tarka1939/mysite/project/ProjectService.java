package io.github.tarka1939.mysite.project;

import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import io.github.tarka1939.mysite.DuplicateRepoFullNameException;
import io.github.tarka1939.mysite.PageResponse;
import io.github.tarka1939.mysite.ResourceNotFoundException;
import io.github.tarka1939.mysite.TagRequiredToPublishException;

@Service
public class ProjectService {

    private final ProjectRepository projectRepository;
    private final TagRepository tagRepository;
    private final ApplicationEventPublisher eventPublisher;

    public ProjectService(
        ProjectRepository projectRepository,
        TagRepository tagRepository,
        ApplicationEventPublisher eventPublisher
    ) {
        this.projectRepository = projectRepository;
        this.tagRepository = tagRepository;
        this.eventPublisher = eventPublisher;
    }

    /**
     * The placeholder description an auto-created draft arrives with. Deliberately not the
     * repository's GitHub description: the Phase 7a ADR's first rule is that sync never writes a
     * curated field, and the rule is unconditional rather than "except when the field is empty",
     * so a later change cannot widen it into the update path. This text is also the more useful
     * thing to show, since it says what the owner has to do next.
     *
     * <p>Only ever seen in the admin UI -- a draft is not on the public site.
     */
    static String placeholderDescriptionFor(String repoFullName) {
        return "Draft created automatically from the GitHub repository " + repoFullName
            + ". Write a description here before publishing it.";
    }

    @Transactional
    public ProjectResponse createProject(ProjectWriteRequest request) {
        // Absent means published, which is what POST has always done -- see
        // ProjectWriteRequest.published for why the two verbs read the same silence differently.
        // Worked out once, before anything is written, so the tag rule judges the very value that
        // is stored: a create that omits published publishes, and is held to the rule.
        boolean published = request.published() == null || request.published();
        requireTagsToPublish(published, request.tags());

        Project project = new Project(request.title(), request.description());
        project.setLinks(request.links().stream().map(l -> new Link(l.label(), l.url())).toList());
        project.setImages(request.images().toArray(new String[0]));
        project.setTags(resolveTags(request.tags()));
        project.setStartedOn(request.startedOn());
        project.setCompletedOn(request.completedOn());
        project.setPublished(published);
        // Absent means not featured: unlike published, nothing was ever featured by default, so
        // featuring takes an explicit true (ProjectWriteRequest.featured).
        project.setFeatured(Boolean.TRUE.equals(request.featured()));
        if (request.repoFullName() != null) {
            requireRepoFullNameUnclaimed(request.repoFullName(), null);
            project.setRepoFullName(request.repoFullName());
        }

        // saveAndFlush (not save): @CreationTimestamp/@UpdateTimestamp are populated by
        // Hibernate at flush time. A plain save() defers that flush to transaction commit,
        // which happens after this method returns - the response DTO would see null
        // createdAt/updatedAt otherwise.
        Project saved = projectRepository.saveAndFlush(project);
        eventPublisher.publishEvent(new ProjectCreatedEvent(saved.getId()));
        return ProjectResponse.from(saved);
    }

    /**
     * The public listing: published projects only, and nothing the caller sends changes that.
     *
     * <p>Its own method calling its own query rather than a {@code publishedOnly} flag shared
     * with {@link #listAllProjects} -- see ProjectRepository's note. The site's most public
     * surface should not be one boolean away from serving the owner's drafts, which since Phase
     * 7a can be auto-created from private repositories.
     *
     * <p>Ordered by {@link ProjectRepository#PUBLIC_ORDER} and nothing else (#88): only the page
     * number and size of {@code pageable} are used. A sort it carries is dropped rather than
     * appended, since Spring Data would add it after the query's own ORDER BY, where it could
     * only break ties the order has already broken - or, placed first by a later refactor,
     * silently replace the order the owner decided on. {@link #toPageResponse} keeps the order
     * the id query returned.
     */
    @Transactional(readOnly = true)
    public PageResponse<ProjectResponse> listPublishedProjects(Pageable pageable, List<String> tagNames) {
        Pageable unsorted = PageRequest.of(pageable.getPageNumber(), pageable.getPageSize());
        return toPageResponse(hasTagFilter(tagNames)
            ? projectRepository.findPublishedIdsByTagNamesIgnoreCase(lowercased(tagNames), unsorted)
            : projectRepository.findPublishedIds(unsorted));
    }

    /**
     * The admin listing: everything, drafts included, behind {@code hasRole('ADMIN')} on
     * {@link AdminProjectController}. Same paging and tag filtering as the public one.
     */
    @Transactional(readOnly = true)
    public PageResponse<ProjectResponse> listAllProjects(Pageable pageable, List<String> tagNames) {
        return toPageResponse(hasTagFilter(tagNames)
            ? projectRepository.findIdsByTagNamesIgnoreCase(lowercased(tagNames), pageable)
            : projectRepository.findAllIds(pageable));
    }

    /**
     * The public detail read. An unpublished project throws the same
     * {@link ResourceNotFoundException} an unknown id does, so it answers 404 and not 403: a 403
     * would confirm that the id names a real project, which is the one fact a draft is
     * withholding. See docs/openapi.yaml.
     */
    @Transactional(readOnly = true)
    public ProjectResponse getPublishedProject(UUID id) {
        return ProjectResponse.from(projectRepository.findByIdAndPublishedTrue(id)
            .orElseThrow(() -> new ResourceNotFoundException("Project not found: " + id)));
    }

    /** The admin detail read: any project, draft or not. */
    @Transactional(readOnly = true)
    public ProjectResponse getProject(UUID id) {
        return ProjectResponse.from(findProjectOrThrow(id));
    }

    // ---------------------------------------------------------------------------------------
    // For the analytics module (Phase 7c, #58/#59). Three narrow questions rather than access to
    // the repository or the entity: analytics may ask whether an event names something on the
    // public site, and what the dashboard should call a project and its links, and nothing more.
    // ---------------------------------------------------------------------------------------

    /**
     * Whether {@code id} names a project on the public site. False for a draft and for an id that
     * names nothing, which the caller does not get to tell apart -- the same reason
     * {@link #getPublishedProject} answers both with one 404.
     */
    @Transactional(readOnly = true)
    public boolean isPublishedProject(UUID id) {
        return projectRepository.existsByIdAndPublishedTrue(id);
    }

    /**
     * Whether {@code url} is exactly one of a published project's current link URLs. Exact means
     * {@code String.equals}: no case folding, no trailing-slash or scheme normalisation, since
     * the client sends the URL as the project's {@code links} gave it. False for a draft or an
     * unknown id, as {@link #isPublishedProject} is.
     */
    @Transactional(readOnly = true)
    public boolean isPublishedProjectLink(UUID id, String url) {
        return projectRepository.findByIdAndPublishedTrue(id)
            .map(project -> project.getLinks().stream().anyMatch(link -> url.equals(link.url())))
            .orElse(false);
    }

    /**
     * The title and current links of each project among {@code ids} that still exists, published
     * or not, in one query. An id with no project -- deleted since -- is simply absent from the
     * map, which is how the caller learns it was deleted.
     */
    @Transactional(readOnly = true)
    public Map<UUID, ProjectTitleAndLinks> findTitlesAndLinks(Collection<UUID> ids) {
        if (ids.isEmpty()) {
            return Map.of();
        }
        Map<UUID, ProjectTitleAndLinks> byId = new HashMap<>();
        for (Project project : projectRepository.findAllById(ids)) {
            byId.put(project.getId(), new ProjectTitleAndLinks(project.getId(), project.getTitle(), project.getLinks()));
        }
        return byId;
    }

    /**
     * Which project tracks this repository, drafts included, or empty. For the proposal module
     * (#356), so a proposal that names only a repository lands on the project GitHub sync already
     * made for it instead of asking for a second one. Matched as a webhook delivery is.
     */
    @Transactional(readOnly = true)
    public Optional<UUID> findIdByRepoFullName(String repoFullName) {
        return projectRepository.findByRepoFullNameIgnoreCase(repoFullName).map(Project::getId);
    }

    private static boolean hasTagFilter(List<String> tagNames) {
        return tagNames != null && !tagNames.isEmpty();
    }

    private static List<String> lowercased(List<String> tagNames) {
        return tagNames.stream().map(String::toLowerCase).toList();
    }

    private PageResponse<ProjectResponse> toPageResponse(Page<UUID> idPage) {
        Map<UUID, Project> byId = new HashMap<>();
        projectRepository.findAllById(idPage.getContent()).forEach(p -> byId.put(p.getId(), p));

        // byId.get(id) can miss if a project was deleted between the id query above and
        // findAllById -- filter rather than let ProjectResponse.from(null) NPE into a 500 for
        // what's a normal (if rare) concurrent-delete race, not an error condition.
        List<ProjectResponse> content = idPage.getContent().stream()
            .map(byId::get)
            .filter(Objects::nonNull)
            .map(ProjectResponse::from)
            .toList();

        return PageResponse.from(idPage, content);
    }

    @Transactional
    public ProjectResponse updateProject(UUID id, ProjectWriteRequest request) {
        Project project = findProjectOrThrow(id);

        // NOT a full replacement, unlike the fields below, and the asymmetry is the point.
        // published is newer than the clients that PUT to this endpoint, so a body that omits it
        // is not asking for it to be cleared -- it predates it. Reading that silence as
        // "un-publish" would blank a live project on its next edit. See
        // ProjectWriteRequest.published.
        //
        // Worked out before anything on the entity changes, because the tag rule needs the stored
        // value: a PUT that omits published against a live project leaves it live, so it is held
        // to the rule exactly as an explicit true is.
        //
        // Reading the stored value and then writing is a check-then-act in CLAUDE.md's sense,
        // considered rather than missed: requireTagsToPublish says why it cannot leave a published
        // project untagged.
        boolean published = request.published() != null ? request.published() : project.isPublished();
        requireTagsToPublish(published, request.tags());

        project.setTitle(request.title());
        project.setDescription(request.description());
        project.setLinks(request.links().stream().map(l -> new Link(l.label(), l.url())).toList());
        project.setImages(request.images().toArray(new String[0]));
        // Always a new set: replacing it is what makes the flush write the project row, published
        // included, alongside the tags. Read requireTagsToPublish before changing how tags are
        // written here.
        project.setTags(resolveTags(request.tags()));
        // Unconditional assignment, including null: PUT is a full replacement, so omitting
        // startedOn/completedOn clears them rather than preserving what's stored. Skipping
        // the write when the incoming value is null would make it impossible to un-set a
        // date, and would silently diverge from the contract's stated semantics.
        project.setStartedOn(request.startedOn());
        project.setCompletedOn(request.completedOn());

        // The value worked out above: the request's, or the stored one when it said nothing.
        project.setPublished(published);
        // NOT unconditional, for published's reason: a PUT that omits featured is not asking to
        // un-feature the project. The seed script's re-apply and the admin list's Publish toggle
        // both send such a PUT (ProjectWriteRequest.featured).
        if (request.featured() != null) {
            project.setFeatured(request.featured());
        }
        // NOT unconditional either, for published's reason: an older client's PUT that omits
        // repoFullName is not a request to unlink.
        if (request.repoFullName() != null) {
            requireRepoFullNameUnclaimed(request.repoFullName(), id);
            project.setRepoFullName(request.repoFullName());
        }

        // saveAndFlush for the same reason as createProject: @UpdateTimestamp only bumps at
        // flush time, and this endpoint (unlike create) is exactly the one flagged in the
        // Phase 2 kickoff as likely to reintroduce the null-timestamp bug if this is missed.
        Project saved = projectRepository.saveAndFlush(project);
        return ProjectResponse.from(saved);
    }

    @Transactional
    public void deleteProject(UUID id) {
        Project project = findProjectOrThrow(id);
        projectRepository.delete(project);
    }

    /**
     * Everything a verified GitHub webhook delivery is allowed to change, and the only entry
     * point into this module that {@code githubsync} calls.
     *
     * <p>Two rules from the Phase 7a ADR are enforced here, and neither by good behaviour:
     *
     * <ul>
     *   <li><b>No curated field is written.</b> The argument type cannot carry one
     *       ({@link GithubRepositoryMetadata} has four components), and the upsert's
     *       {@code DO UPDATE SET} list names only the three GitHub-authoritative columns. Two
     *       independent gates, because the failure is destroying prose the owner wrote.</li>
     *   <li><b>An unmatched repository becomes a draft, never a live entry.</b> The insert half
     *       writes {@code published = false} as a literal, so there is no path through this
     *       method that puts an automatically-created project on the public site.</li>
     * </ul>
     *
     * <p>The read either side of the upsert is only to report which of the two happened; nothing
     * branches on it, and the upsert -- not the read -- is what decides. See
     * {@link ProjectRepository#upsertFromGithub} for why that is an upsert rather than a
     * find-then-write.
     */
    @Transactional
    public ProjectSyncOutcome syncFromGithub(GithubRepositoryMetadata metadata) {
        boolean claimedAlready =
            projectRepository.findByRepoFullNameIgnoreCase(metadata.repoFullName()).isPresent();

        projectRepository.upsertFromGithub(
            UUID.randomUUID(),
            metadata.repoFullName(),
            metadata.shortName(),
            placeholderDescriptionFor(metadata.repoFullName()),
            metadata.lastPushedAt(),
            metadata.defaultBranch(),
            metadata.archived());

        Project project = projectRepository.findByRepoFullNameIgnoreCase(metadata.repoFullName())
            .orElseThrow(() -> new IllegalStateException(
                "upsertFromGithub should guarantee a project for " + metadata.repoFullName()));

        return new ProjectSyncOutcome(project.getId(), !claimedAlready);
    }

    private Project findProjectOrThrow(UUID id) {
        return projectRepository.findById(id)
            .orElseThrow(() -> new ResourceNotFoundException("Project not found: " + id));
    }

    /**
     * A repository may be claimed by at most one project, so that a delivery matches exactly
     * one. {@code ux_project_repo_full_name_lower} is the real guarantee; this exists to turn
     * the violation into a 409 the admin form can render instead of a constraint error.
     *
     * <p>Knowingly a check-then-act, in the sense of CLAUDE.md's checklist, and accepted rather
     * than missed: two concurrent writes claiming one repository would both pass this and one
     * would then fail on the index as a 500. There is a single admin account and these are
     * hand-driven form submissions, so the racing pair does not occur in this system's traffic
     * -- the same call {@code ContactService.submit} makes about its rate-limit count. The
     * sync path, where concurrency is real because GitHub supplies it, does not use this: it
     * goes through an atomic upsert.
     *
     * @param selfId the project being updated, exempt from colliding with itself, or null on
     *     create
     */
    private void requireRepoFullNameUnclaimed(String repoFullName, UUID selfId) {
        projectRepository.findByRepoFullNameIgnoreCase(repoFullName)
            .filter(other -> !other.getId().equals(selfId))
            .ifPresent(other -> {
                throw new DuplicateRepoFullNameException(
                    "Another project already tracks the repository " + repoFullName);
            });
    }

    /**
     * A published project needs at least one tag; a draft may have none (#148, the owner's option
     * 3, "drafts are exempt"). Judged on the state the write leaves behind: {@code published} is
     * the value about to be stored, which each caller works out first, not the field the request
     * happened to carry. Not applied to rows already stored -- only to writes.
     *
     * <p><b>Why this is not {@code @Size(min = 1)} on {@code ProjectWriteRequest.tags}.</b> Whether
     * the rule applies depends on {@code published}, so a field constraint would also refuse a
     * tagless draft, which is exactly what a GitHub webhook creates and what #148 exists to let the
     * owner save. A class-level constraint on the request gets only part of the way: it can see an
     * explicit {@code published: true}, but one record serves both verbs, so it cannot tell that an
     * omitted {@code published} means true on POST and "unchanged" on PUT, and it cannot see the
     * stored value the PUT case turns on. Split between such a constraint and this method, the rule
     * would live in two places with neither of them complete, so all of it lives here.
     *
     * <p><b>Concurrency.</b> On PUT the {@code published} judged here was read at the start of the
     * request and can change before the flush: a check-then-act in CLAUDE.md's sense. A published
     * project with no tags is <b>not reachable</b> through it. That one of two concurrent edits is
     * lost is <b>accepted</b>, as it always was here.
     *
     * <ul>
     *   <li>GitHub sync cannot be the other writer. {@link ProjectRepository#upsertFromGithub}'s
     *       {@code DO UPDATE SET} names neither {@code published} nor the tags, and its insert half
     *       writes {@code published = false} with no tags, so sync can neither publish a project
     *       nor strip one.</li>
     *   <li>A second admin PUT to the same project can be, but every PUT writes its
     *       {@code published} and its tags together, in one flush that starts by updating the
     *       project row. {@link #updateProject} always replaces the tags set; replacing it makes
     *       the row dirty even when no column changed; and with no {@code @DynamicUpdate} (none
     *       here, and nothing enables it globally) that UPDATE writes every updatable column,
     *       the {@code published} this request judged included, before {@code project_tags} is
     *       rewritten. Two such flushes queue on the row lock, so whichever commits last lands its
     *       whole pair, and each pair passed this check against what it read. The other edit is
     *       lost -- last-write-wins, since {@code Project} has no {@code @Version} -- which is the
     *       standing behaviour, and the racing pair needs two admin submissions within one
     *       request's span from a single admin account: the call
     *       {@link #requireRepoFullNameUnclaimed} makes.</li>
     * </ul>
     *
     * "Replacing the set makes the row dirty" is the step everything rests on, and it is
     * Hibernate's behaviour rather than this code's. Without it, a PUT that changed no column would
     * only rewrite {@code project_tags}, and a tagless save of a draft racing a publish of it could
     * end published with no tags. Observed on Hibernate 7.4, and pinned by
     * {@code ProjectUpdateStaleReadIntegrationTest}, which is what notices if a change to how the
     * tags are written, or a Hibernate upgrade, takes it away.
     */
    private static void requireTagsToPublish(boolean published, List<String> tagNames) {
        if (published && tagNames.isEmpty()) {
            throw new TagRequiredToPublishException();
        }
    }

    private Set<Tag> resolveTags(List<String> tagNames) {
        Set<Tag> tags = new HashSet<>();
        for (String name : tagNames) {
            // upsertByName + re-fetch (not findOrElseSave) to avoid a check-then-act race:
            // two concurrent requests creating the same new tag would otherwise both miss
            // the find and both attempt to insert, tripping ux_tag_name_lower on one of them.
            tagRepository.upsertByName(name);
            Tag tag = tagRepository.findByNameIgnoreCase(name).orElseThrow(
                () -> new IllegalStateException("Tag upsert should guarantee existence: " + name));
            tags.add(tag);
        }
        return tags;
    }
}
