package io.github.tarka1939.mysite.proposal;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;

/**
 * Body of {@code POST /admin/proposals/{id}/approve}.
 *
 * @param content what to apply instead of what was proposed, or null to apply that as it is
 * @param publish boxed so that leaving it out is a 400 rather than a silent false
 */
public record ProposalApproval(@Valid ProposalContent content, @NotNull Boolean publish) {
}
