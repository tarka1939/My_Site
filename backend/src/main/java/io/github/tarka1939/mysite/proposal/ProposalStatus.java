package io.github.tarka1939.mysite.proposal;

/** Every status but {@link #PENDING} is final. */
public enum ProposalStatus {
    PENDING,
    APPROVED,
    REJECTED,
    /** A newer proposal for the same target from the same source took its place. */
    SUPERSEDED
}
