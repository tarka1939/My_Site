package io.github.tarka1939.mysite.proposal;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import jakarta.persistence.LockModeType;

interface ContentProposalRepository extends JpaRepository<ContentProposal, UUID> {

    Page<ContentProposal> findByStatus(ProposalStatus status, Pageable pageable);

    /**
     * For deciding. {@code SELECT ... FOR UPDATE}, so of two decisions on one proposal the second
     * waits for the first to commit, then reads the status it left and is refused.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT p FROM ContentProposal p WHERE p.id = :id")
    Optional<ContentProposal> findByIdForUpdate(@Param("id") UUID id);

    /**
     * Retires what {@code source} still has pending for one target. {@code projectId} is null for
     * the About page, where the target alone identifies it. Not for a proposal to add a project:
     * see {@link #supersedePendingNewProject}.
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
        UPDATE ContentProposal p
           SET p.status = io.github.tarka1939.mysite.proposal.ProposalStatus.SUPERSEDED, p.decidedAt = :at
         WHERE p.status = io.github.tarka1939.mysite.proposal.ProposalStatus.PENDING
           AND p.source = :source
           AND p.target = :target
           AND p.projectId IS NOT DISTINCT FROM :projectId
        """)
    int supersedePending(
        @Param("source") String source,
        @Param("target") ProposalTarget target,
        @Param("projectId") UUID projectId,
        @Param("at") Instant at);

    /**
     * Retires what {@code source} still has pending to add a project for one repository. Matched in
     * any case, as {@code ProjectService.findIdByRepoFullName} is. Native, because the name is inside
     * the jsonb column.
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(nativeQuery = true, value = """
        UPDATE content_proposal
           SET status = 'SUPERSEDED', decided_at = :at
         WHERE status = 'PENDING'
           AND source = :source
           AND target = 'PROJECT'
           AND project_id IS NULL
           AND lower(proposed -> 'project' ->> 'repoFullName') = lower(:repoFullName)
        """)
    int supersedePendingNewProject(
        @Param("source") String source,
        @Param("repoFullName") String repoFullName,
        @Param("at") Instant at);
}
