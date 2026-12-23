package io.github.tarka1939.mysite.guesthelper;

import java.util.List;
import java.util.UUID;

/**
 * Matches docs/openapi.yaml's GuestAnswer schema.
 *
 * @param answer plain text, never Markdown or HTML
 * @param projects the published projects the answer is about
 */
public record GuestAnswer(String answer, List<AboutProject> projects) {

    public record AboutProject(UUID id, String title) {
    }
}
