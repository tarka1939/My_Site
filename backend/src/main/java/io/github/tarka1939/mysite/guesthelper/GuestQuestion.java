package io.github.tarka1939.mysite.guesthelper;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Matches docs/openapi.yaml's GuestQuestion schema. */
public record GuestQuestion(@NotBlank @Size(max = 500) String question) {
}
