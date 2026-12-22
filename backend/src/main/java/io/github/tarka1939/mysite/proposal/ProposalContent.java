package io.github.tarka1939.mysite.proposal;

import jakarta.validation.Valid;

/**
 * What a proposal carries, and the shape both of its jsonb columns hold. Exactly one component is
 * set, which {@link ProposalService} checks, since the error depends on the target.
 */
public record ProposalContent(@Valid ProposedProject project, String aboutBody) {

    static ProposalContent ofProject(ProposedProject project) {
        return new ProposalContent(project, null);
    }

    static ProposalContent ofAbout(String body) {
        return new ProposalContent(null, body);
    }
}
