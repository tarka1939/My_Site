package io.github.tarka1939.mysite.curator;

import java.util.List;

import io.github.tarka1939.mysite.project.LinkDto;

/** What Claude answers, in the shape {@link ClaudeCurator#SCHEMA} holds it to. Null is "no change". */
record CuratorDraft(ProjectText project, AboutEdit about) {

    record ProjectText(
        String reason, String title, String description, List<String> tags, List<LinkDto> links, boolean featured
    ) {
    }

    /** One passage of the About page and what to put in its place, so the rest cannot drift. */
    record AboutEdit(String reason, String find, String replace) {
    }
}
