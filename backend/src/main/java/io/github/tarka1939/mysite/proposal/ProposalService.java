package io.github.tarka1939.mysite.proposal;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import io.github.tarka1939.mysite.InMemoryRateLimiter;
import io.github.tarka1939.mysite.InvalidProposalException;
import io.github.tarka1939.mysite.PageResponse;
import io.github.tarka1939.mysite.ProposalConflictException;
import io.github.tarka1939.mysite.RateLimitExceededException;
import io.github.tarka1939.mysite.ResourceNotFoundException;
import io.github.tarka1939.mysite.about.AboutPageService;
import io.github.tarka1939.mysite.about.AboutPageWriteRequest;
import io.github.tarka1939.mysite.project.ProjectResponse;
import io.github.tarka1939.mysite.project.ProjectService;
import io.github.tarka1939.mysite.project.ProjectWriteRequest;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import jakarta.validation.Validator;

/**
 * The rules of the review inbox (#356; docs/DECISIONS.md, 2026-12-22). {@link #submit} only ever
 * writes a proposal. {@link #approve} is the one path from a proposal to the site's content, and it
 * runs on the admin's request alone.
 */
@Service
@ConditionalOnProposalsEnabled
public class ProposalService {

    /** One fixed key: every submitter shares the one credential. See InMemoryRateLimiter's key contract. */
    private static final String RATE_LIMIT_KEY = "proposals:submit";
    static final int MAX_SUBMISSIONS = 60;
    private static final Duration RATE_LIMIT_WINDOW = Duration.ofHours(1);

    private final ContentProposalRepository repository;
    private final ProjectService projectService;
    private final AboutPageService aboutPageService;
    private final InMemoryRateLimiter rateLimiter;
    private final Validator validator;

    public ProposalService(
        ContentProposalRepository repository,
        ProjectService projectService,
        AboutPageService aboutPageService,
        InMemoryRateLimiter rateLimiter,
        Validator validator
    ) {
        this.repository = repository;
        this.projectService = projectService;
        this.aboutPageService = aboutPageService;
        this.rateLimiter = rateLimiter;
        this.validator = validator;
    }

    /**
     * Files a proposal. Superseding the source's earlier one and inserting this one are two
     * statements with no lock between them, so two submissions at the same moment can both stay
     * pending. Accepted, for the reasons the ADR gives: the admin sees both, and approving one stops
     * the other wherever the two overlap.
     */
    @Transactional
    public ProposalReceipt submit(ProposalSubmission submission) {
        if (!rateLimiter.tryAcquire(RATE_LIMIT_KEY, MAX_SUBMISSIONS, RATE_LIMIT_WINDOW)) {
            throw new RateLimitExceededException("Too many proposals. Try again later.");
        }
        ProposalContent proposed = submission.content();
        ProposalTarget target = targetOf(proposed);
        if (target == ProposalTarget.ABOUT && submission.projectId() != null) {
            throw new InvalidProposalException("projectId", "not allowed with content.aboutBody");
        }

        UUID projectId = target == ProposalTarget.PROJECT
            ? resolveProjectId(submission.projectId(), proposed.project()).orElse(null)
            : null;
        ProposalContent base = currentContent(target, projectId);
        requireValid(target, proposed, base);
        if (changesNothing(target, proposed, base)) {
            throw new InvalidProposalException("content", "changes nothing on the site");
        }

        Instant now = Instant.now();
        if (target == ProposalTarget.ABOUT || projectId != null) {
            repository.supersedePending(submission.source(), target, projectId, now);
        }
        if (target == ProposalTarget.PROJECT) {
            // Only a repository says that two proposals to add a project mean the same one. Asked for
            // an existing project too: it may have been created since the earlier proposal.
            String repoFullName = proposed.project().over(base == null ? null : base.project()).repoFullName();
            if (repoFullName != null) {
                repository.supersedePendingNewProject(submission.source(), repoFullName, now);
            }
        }
        ContentProposal saved = repository.save(new ContentProposal(
            target, projectId, submission.source(), submission.reason(), proposed, base, now));
        return new ProposalReceipt(saved.getId(), saved.getStatus());
    }

    @Transactional(readOnly = true)
    public PageResponse<ProposalResponse> list(ProposalStatus status, Pageable pageable) {
        Page<ContentProposal> page = status == null
            ? repository.findAll(pageable)
            : repository.findByStatus(status, pageable);
        return PageResponse.from(page, page.getContent().stream().map(ProposalResponse::from).toList());
    }

    @Transactional(readOnly = true)
    public ProposalDetailResponse get(UUID id) {
        ContentProposal proposal = repository.findById(id).orElseThrow(() -> notFound(id));
        ProposalTarget target = proposal.getTarget();
        UUID projectId = proposal.getProjectId();

        ProposalContent current;
        boolean published;
        if (target == ProposalTarget.PROJECT && projectId != null) {
            ProjectResponse project = projectService.getProject(projectId);
            current = ProposalContent.ofProject(ProposedProject.snapshotOf(project));
            published = project.published();
        } else {
            current = currentContent(target, null);
            published = target == ProposalTarget.ABOUT;
        }
        return new ProposalDetailResponse(
            ProposalResponse.from(proposal), proposal.getProposed(), current, published,
            proposal.isPending() && isStale(proposal, current, proposal.getProposed()));
    }

    /**
     * Writes the proposal to the site and marks it approved, in one transaction, so neither can
     * happen without the other.
     *
     * <p>The staleness check reads the content and then writes it, with no lock on the project or
     * the page: a check-then-act in CLAUDE.md's sense, accepted. Losing the race takes the admin
     * saving an edit form in the instant they approve, and it ends as two of their saves would, last
     * write wins. The proposal's own row is locked, so approving twice cannot apply twice.
     */
    @Transactional
    public ProposalResponse approve(UUID id, ProposalApproval approval) {
        ContentProposal proposal = findPendingForUpdate(id);
        ProposalTarget target = proposal.getTarget();
        ProposalContent current = currentContent(target, proposal.getProjectId());
        ProposalContent toApply = approval.content() != null ? approval.content() : proposal.getProposed();
        if (targetOf(toApply) != target) {
            throw new InvalidProposalException("content", "must match what the proposal changes");
        }
        // The admin's edit is checked as well, since it can name a field the proposal did not.
        if (isStale(proposal, current, proposal.getProposed()) || isStale(proposal, current, toApply)) {
            throw new ProposalConflictException(
                "The content has changed since this proposal was made. Reject it and ask for a new one.");
        }
        requireValid(target, toApply, current);

        UUID projectId = proposal.getProjectId();
        if (target == ProposalTarget.ABOUT) {
            aboutPageService.replace(toApply.aboutBody());
        } else if (projectId == null) {
            // An explicit true or false: a create that omits published publishes.
            projectId = projectService.createProject(toApply.project().toWriteRequest(approval.publish())).id();
        } else {
            // True or unchanged, never false: approving a text change must not take a project down.
            projectService.updateProject(projectId, toApply.project().over(current.project())
                .toWriteRequest(approval.publish() ? Boolean.TRUE : null));
        }
        proposal.approve(projectId, Instant.now());
        return ProposalResponse.from(proposal);
    }

    @Transactional
    public ProposalResponse reject(UUID id) {
        ContentProposal proposal = findPendingForUpdate(id);
        proposal.reject(Instant.now());
        return ProposalResponse.from(proposal);
    }

    private ContentProposal findPendingForUpdate(UUID id) {
        ContentProposal proposal = repository.findByIdForUpdate(id).orElseThrow(() -> notFound(id));
        if (!proposal.isPending()) {
            throw new ProposalConflictException("This proposal has already been decided.");
        }
        return proposal;
    }

    private static ResourceNotFoundException notFound(UUID id) {
        return new ResourceNotFoundException("Proposal not found: " + id);
    }

    private static ProposalTarget targetOf(ProposalContent content) {
        if ((content.project() == null) == (content.aboutBody() == null)) {
            throw new InvalidProposalException("content", "must have exactly one of project and aboutBody");
        }
        return content.project() != null ? ProposalTarget.PROJECT : ProposalTarget.ABOUT;
    }

    /** An unknown {@code projectId} is found out by the read that follows, as a 404. */
    private Optional<UUID> resolveProjectId(UUID projectId, ProposedProject proposed) {
        if (projectId != null || proposed.repoFullName() == null) {
            return Optional.ofNullable(projectId);
        }
        return projectService.findIdByRepoFullName(proposed.repoFullName());
    }

    /** What the target holds now, or null for a project that does not exist yet. */
    private ProposalContent currentContent(ProposalTarget target, UUID projectId) {
        if (target == ProposalTarget.ABOUT) {
            return ProposalContent.ofAbout(aboutPageService.get().body());
        }
        return projectId == null
            ? null
            : ProposalContent.ofProject(ProposedProject.snapshotOf(projectService.getProject(projectId)));
    }

    /**
     * Whether a field {@code written} names has changed since the proposal was made. The others keep
     * their live value ({@link ProposedProject#over}), so a change to one of them is in no danger.
     * By content, not by updated_at: GitHub sync moves that on every push.
     */
    private static boolean isStale(ContentProposal proposal, ProposalContent current, ProposalContent written) {
        ProposalContent base = proposal.getBase();
        if (base == null) {
            return false;
        }
        if (proposal.getTarget() == ProposalTarget.ABOUT) {
            return !base.equals(current);
        }
        return !base.project().onlyNamedBy(written.project())
            .equals(current.project().onlyNamedBy(written.project()));
    }

    private static boolean changesNothing(ProposalTarget target, ProposalContent proposed, ProposalContent base) {
        if (target == ProposalTarget.ABOUT) {
            return proposed.equals(base);
        }
        return base != null && proposed.project().over(base.project()).equals(base.project());
    }

    /**
     * The admin endpoints' own limits, on what applying {@code proposed} would write. Run by hand
     * because Bean Validation runs at a controller's edge, and neither service is behind one here.
     */
    private void requireValid(ProposalTarget target, ProposalContent proposed, ProposalContent current) {
        if (target == ProposalTarget.ABOUT) {
            validate(new AboutPageWriteRequest(proposed.aboutBody()));
            return;
        }
        ProposedProject merged = proposed.project().over(current == null ? null : current.project());
        ProjectWriteRequest request = merged.toWriteRequest(null);
        validate(request);
    }

    private <T> void validate(T request) {
        Set<ConstraintViolation<T>> violations = validator.validate(request);
        if (!violations.isEmpty()) {
            throw new ConstraintViolationException(violations);
        }
    }
}
