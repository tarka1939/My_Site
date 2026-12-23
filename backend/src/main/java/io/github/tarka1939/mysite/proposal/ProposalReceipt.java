package io.github.tarka1939.mysite.proposal;

import java.util.UUID;

/** All a submitter is told. The submit-only key reads nothing back, so this must not grow. */
public record ProposalReceipt(UUID id, ProposalStatus status) {
}
