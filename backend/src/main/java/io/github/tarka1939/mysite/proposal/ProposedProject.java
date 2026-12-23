package io.github.tarka1939.mysite.proposal;

import java.time.LocalDate;
import java.util.List;

import io.github.tarka1939.mysite.project.LinkDto;
import io.github.tarka1939.mysite.project.ProjectResponse;
import io.github.tarka1939.mysite.project.ProjectWriteRequest;
import io.github.tarka1939.mysite.project.TagResponse;

import jakarta.validation.constraints.NotNull;

/**
 * A project's curated fields. In a proposal each is optional and null means "leave it as it is"; in a
 * snapshot of a live project every field is what the project holds.
 *
 * <p>Only null list elements are refused here. Every other limit is {@link ProjectWriteRequest}'s,
 * checked on what {@link #over} returns, so the two cannot drift apart.
 *
 * <p>There is no {@code published}: whether a project is public is the admin's choice at approval.
 */
public record ProposedProject(
    String title,
    String description,
    List<@NotNull LinkDto> links,
    List<@NotNull String> images,
    List<@NotNull String> tags,
    LocalDate startedOn,
    LocalDate completedOn,
    Boolean featured,
    String repoFullName
) {

    /**
     * The project's curated content now. Tags are sorted because the project keeps them as a set,
     * and two snapshots of an unchanged project have to be equal.
     */
    static ProposedProject snapshotOf(ProjectResponse project) {
        return new ProposedProject(
            project.title(),
            project.description(),
            project.links().stream().map(link -> new LinkDto(link.label(), link.url())).toList(),
            project.images(),
            sorted(project.tags().stream().map(TagResponse::name).toList()),
            project.startedOn(),
            project.completedOn(),
            project.featured(),
            project.repoFullName());
    }

    /**
     * This proposal applied to {@code current}: its own values where it has them, and
     * {@code current}'s elsewhere. {@code current} is null for a new project.
     */
    ProposedProject over(ProposedProject current) {
        if (current == null) {
            return this;
        }
        return new ProposedProject(
            orElse(title, current.title),
            orElse(description, current.description),
            orElse(links, current.links),
            orElse(images, current.images),
            tags == null ? current.tags : sorted(tags),
            orElse(startedOn, current.startedOn),
            orElse(completedOn, current.completedOn),
            orElse(featured, current.featured),
            orElse(repoFullName, current.repoFullName));
    }

    /** This project's values for the fields {@code proposal} names, and null for the rest. */
    ProposedProject onlyNamedBy(ProposedProject proposal) {
        return new ProposedProject(
            proposal.title == null ? null : title,
            proposal.description == null ? null : description,
            proposal.links == null ? null : links,
            proposal.images == null ? null : images,
            proposal.tags == null ? null : tags,
            proposal.startedOn == null ? null : startedOn,
            proposal.completedOn == null ? null : completedOn,
            proposal.featured == null ? null : featured,
            proposal.repoFullName == null ? null : repoFullName);
    }

    /** @param published as {@link ProjectWriteRequest#published()}, null for unchanged */
    ProjectWriteRequest toWriteRequest(Boolean published) {
        return new ProjectWriteRequest(
            title, description, links, images, tags, startedOn, completedOn, published, featured, repoFullName);
    }

    private static List<String> sorted(List<String> tagNames) {
        return tagNames.stream().sorted().toList();
    }

    private static <T> T orElse(T proposed, T current) {
        return proposed != null ? proposed : current;
    }
}
