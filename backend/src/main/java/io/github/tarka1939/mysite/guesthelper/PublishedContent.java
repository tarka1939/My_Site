package io.github.tarka1939.mysite.guesthelper;

import java.time.LocalDate;
import java.util.List;

import io.github.tarka1939.mysite.project.LinkDto;

/** All that Claude is given to answer from: what any visitor can already read. */
record PublishedContent(String aboutPage, List<Project> projects) {

    /** @param number how an answer refers to the project, so that it cannot name one that isn't there */
    record Project(
        int number, String title, String description, List<String> tags, List<LinkDto> links,
        LocalDate startedOn, LocalDate completedOn
    ) {
    }
}
