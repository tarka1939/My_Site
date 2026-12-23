/**
 * Phase 7g, the guest helper (#362): a visitor asks about the projects and Claude answers from what
 * the site publishes. The design is docs/DECISIONS.md's 2026-12-23 ADR on it; the endpoints are
 * docs/openapi.yaml's {@code /guest-helper} and {@code /guest-helper/questions}.
 *
 * <p>Neither a question nor an answer is stored or logged. That is what the privacy page says, so a
 * change here that keeps either is a change to that page first.
 *
 * <p>Behind {@link ConditionalOnGuestHelperEnabled}, off by default, except for
 * {@link GuestHelperStatusController}, which is what says that it is off.
 */
package io.github.tarka1939.mysite.guesthelper;
