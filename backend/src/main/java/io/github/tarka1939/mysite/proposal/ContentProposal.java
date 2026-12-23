package io.github.tarka1939.mysite.proposal;

import java.time.Instant;
import java.util.UUID;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** One suggested change. The columns are described in docs/DATA_MODEL.md. */
@Entity
@Table(name = "content_proposal")
public class ContentProposal {

    @Id
    private UUID id;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false, length = 20)
    private ProposalTarget target;

    // A bare id, not a @ManyToOne: Project belongs to another module.
    @Column(name = "project_id")
    private UUID projectId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private ProposalStatus status;

    @Column(nullable = false, updatable = false, length = 50)
    private String source;

    @Column(nullable = false, updatable = false, length = 500)
    private String reason;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false, updatable = false, columnDefinition = "jsonb")
    private ProposalContent proposed;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(updatable = false, columnDefinition = "jsonb")
    private ProposalContent base;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "decided_at")
    private Instant decidedAt;

    protected ContentProposal() {
        // JPA
    }

    ContentProposal(
        ProposalTarget target, UUID projectId, String source, String reason,
        ProposalContent proposed, ProposalContent base, Instant createdAt
    ) {
        this.id = UUID.randomUUID();
        this.target = target;
        this.projectId = projectId;
        this.status = ProposalStatus.PENDING;
        this.source = source;
        this.reason = reason;
        this.proposed = proposed;
        this.base = base;
        this.createdAt = createdAt;
    }

    void approve(UUID appliedToProjectId, Instant at) {
        this.projectId = appliedToProjectId;
        this.status = ProposalStatus.APPROVED;
        this.decidedAt = at;
    }

    void reject(Instant at) {
        this.status = ProposalStatus.REJECTED;
        this.decidedAt = at;
    }

    boolean isPending() {
        return status == ProposalStatus.PENDING;
    }

    /** What a list calls it: see {@code Proposal.targetTitle} in docs/openapi.yaml. */
    String targetTitle() {
        if (target == ProposalTarget.ABOUT) {
            return "About page";
        }
        return (base != null ? base : proposed).project().title();
    }

    public UUID getId() {
        return id;
    }

    public ProposalTarget getTarget() {
        return target;
    }

    public UUID getProjectId() {
        return projectId;
    }

    public ProposalStatus getStatus() {
        return status;
    }

    public String getSource() {
        return source;
    }

    public String getReason() {
        return reason;
    }

    public ProposalContent getProposed() {
        return proposed;
    }

    public ProposalContent getBase() {
        return base;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getDecidedAt() {
        return decidedAt;
    }
}
