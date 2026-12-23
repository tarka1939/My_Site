package io.github.tarka1939.mysite.proposal;

import java.util.UUID;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** Body of {@code POST /proposals}. */
public record ProposalSubmission(
    @NotBlank @Size(max = 50) String source,
    @NotBlank @Size(max = 500) String reason,
    UUID projectId,
    @NotNull @Valid ProposalContent content
) {
}
