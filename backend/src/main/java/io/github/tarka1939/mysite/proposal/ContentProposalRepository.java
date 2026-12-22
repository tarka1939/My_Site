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
     * see {@code ProposalService.submit}.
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
}
