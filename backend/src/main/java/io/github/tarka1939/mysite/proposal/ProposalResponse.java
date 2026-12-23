package io.github.tarka1939.mysite.proposal;

import java.time.Instant;
import java.util.UUID;

/** Matches docs/openapi.yaml's Proposal schema. */
public record ProposalResponse(
    UUID id,
    ProposalTarget target,
    String targetTitle,
    UUID projectId,
    ProposalStatus status,
    String source,
    String reason,
    Instant createdAt,
    Instant decidedAt
) {
    static ProposalResponse from(ContentProposal proposal) {
        return new ProposalResponse(
            proposal.getId(),
            proposal.getTarget(),
            proposal.targetTitle(),
            proposal.getProjectId(),
            proposal.getStatus(),
            proposal.getSource(),
            proposal.getReason(),
            proposal.getCreatedAt(),
            proposal.getDecidedAt());
    }
}
