/**
 * Phase 7f, the curator (#360): when a synced repository's README may have changed, Claude reads it
 * beside the site's current text and drafts a proposal. The design is docs/DECISIONS.md's 2026-12-23
 * ADR; the table is docs/DATA_MODEL.md's CuratorTask.
 *
 * <p>It writes nothing to the site. Its one output is
 * {@link io.github.tarka1939.mysite.proposal.ProposalService#submit}, and the admin decides from there.
 *
 * <p>Every bean here is behind {@link ConditionalOnCuratorEnabled}, which is off by default.
 */
package io.github.tarka1939.mysite.curator;
