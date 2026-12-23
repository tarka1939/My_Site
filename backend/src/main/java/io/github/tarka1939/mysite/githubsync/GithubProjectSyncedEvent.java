package io.github.tarka1939.mysite.githubsync;

import java.util.UUID;

/**
 * Published after a delivery has updated or created a project. So, unlike
 * {@link GithubDeliveryReceivedEvent}, it is only about a repository on the allowlist, and its
 * project exists. The curator (Phase 7f) listens to it.
 *
 * @param projectId the project that tracks the repository
 * @param publicRepository whether GitHub said the repository is public; false when it did not say
 * @param readmeMayHaveChanged whether the README may read differently now, or the project is new
 */
public record GithubProjectSyncedEvent(UUID projectId, boolean publicRepository, boolean readmeMayHaveChanged) {
}
