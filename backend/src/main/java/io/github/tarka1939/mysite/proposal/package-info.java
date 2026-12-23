/**
 * Phase 7e, the review inbox (#356): content changes arrive as proposals, and the admin's approval
 * is what writes them. The design is docs/DECISIONS.md's 2026-12-22 ADR; the table is
 * docs/DATA_MODEL.md's ContentProposal; the endpoints are docs/openapi.yaml's {@code /proposals} and
 * {@code /admin/proposals}.
 *
 * <p>Depends on {@code project} and {@code about} through their services, so an approved proposal
 * meets every rule an admin's own save does. {@code curator} (Phase 7f) files its suggestions through
 * {@link ProposalService#submit}.
 *
 * <p>Every bean here is behind {@link ConditionalOnProposalsEnabled}, which is off by default. The
 * submit-only key is checked before a request gets here, by
 * {@link io.github.tarka1939.mysite.ProposalKeyAuthorizationManager}.
 */
package io.github.tarka1939.mysite.proposal;
