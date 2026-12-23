package io.github.tarka1939.mysite.curator;

import java.util.List;

import io.github.tarka1939.mysite.project.LinkDto;

/**
 * What Claude is shown. Sent as JSON, whose escaping keeps a README inside its own field: with
 * hand-written delimiters, a README could contain the closing one.
 *
 * @param publishedProjects what the About page can choose from. Titles only, and never a draft
 * @param aboutPage the page's Markdown, or null when this project is a draft and must not be on it
 */
record CuratorInput(
    String repository,
    String readme,
    CurrentProject project,
    List<String> tagsInUse,
    List<PublishedProject> publishedProjects,
    String aboutPage
) {

    record CurrentProject(
        String path, String title, String description, List<String> tags, List<LinkDto> links,
        boolean featured, boolean published
    ) {
    }

    record PublishedProject(String path, String title, boolean featured) {
    }
}
