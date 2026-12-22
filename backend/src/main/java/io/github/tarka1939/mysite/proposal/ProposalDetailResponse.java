package io.github.tarka1939.mysite.proposal;

/** Matches docs/openapi.yaml's ProposalDetail schema. */
public record ProposalDetailResponse(
    ProposalResponse proposal,
    ProposalContent proposed,
    ProposalContent current,
    boolean published,
    boolean stale
) {
}
