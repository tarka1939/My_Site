package io.github.tarka1939.mysite.guesthelper;

import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;

import io.github.tarka1939.mysite.ClientIpHasher;
import io.github.tarka1939.mysite.InMemoryRateLimiter;
import io.github.tarka1939.mysite.PlainDashes;
import io.github.tarka1939.mysite.RateLimitExceededException;
import io.github.tarka1939.mysite.about.AboutPageService;
import io.github.tarka1939.mysite.project.LinkDto;
import io.github.tarka1939.mysite.project.ProjectResponse;
import io.github.tarka1939.mysite.project.ProjectService;
import io.github.tarka1939.mysite.project.TagResponse;

import jakarta.servlet.http.HttpServletRequest;

/** One question, one answer, nothing kept. The limits come first, because everything after them costs money. */
@Service
@ConditionalOnGuestHelperEnabled
class GuestHelperService {

    static final int MAX_PER_DAY = 100;
    static final int MAX_PER_VISITOR = 10;
    /** The same hour the limiter's other callers use, so it holds visitors' keys no longer than before. */
    private static final Duration VISITOR_WINDOW = Duration.ofHours(1);
    private static final int MAX_PROJECTS = 50;
    private static final int MAX_LINKED = 3;

    static final String DECLINED =
        "I can't answer that one. I can tell you about the projects and skills on this site.";

    private final ClaudeAnswerer claude;
    private final ProjectService projects;
    private final AboutPageService about;
    private final ClientIpHasher clientIpHasher;
    private final InMemoryRateLimiter rateLimiter;
    private final DailyQuota today = new DailyQuota(MAX_PER_DAY, Clock.systemUTC());

    GuestHelperService(
        ClaudeAnswerer claude, ProjectService projects, AboutPageService about, ClientIpHasher clientIpHasher,
        InMemoryRateLimiter rateLimiter
    ) {
        this.claude = claude;
        this.projects = projects;
        this.about = about;
        this.clientIpHasher = clientIpHasher;
        this.rateLimiter = rateLimiter;
    }

    boolean isAvailable() {
        return today.hasLeft();
    }

    GuestAnswer answer(String question, HttpServletRequest request) {
        // The visitor's own limit first, so that one who is over it takes nothing from the day's.
        if (!rateLimiter.tryAcquire("guest-helper:" + clientIpHasher.hashOf(request), MAX_PER_VISITOR, VISITOR_WINDOW)) {
            throw new RateLimitExceededException("That is a lot of questions. Please try again in an hour.");
        }
        if (!today.tryTake()) {
            throw new RateLimitExceededException("The question box has reached its limit for today. Please try again tomorrow.");
        }

        List<ProjectResponse> published =
            projects.listPublishedProjects(PageRequest.of(0, MAX_PROJECTS), List.of()).content();
        return claude.answer(content(published), question.strip())
            .map(draft -> new GuestAnswer(PlainDashes.in(draft.answer().strip()), named(draft.projects(), published)))
            .orElseGet(() -> new GuestAnswer(DECLINED, List.of()));
    }

    private PublishedContent content(List<ProjectResponse> published) {
        List<PublishedContent.Project> numbered = new ArrayList<>();
        for (ProjectResponse project : published) {
            numbered.add(new PublishedContent.Project(
                numbered.size() + 1, project.title(), project.description(),
                // Sorted, because they come from a set, and another order would miss the prompt cache.
                project.tags().stream().map(TagResponse::name).sorted().toList(),
                project.links().stream().map(link -> new LinkDto(link.label(), link.url())).toList(),
                project.startedOn(), project.completedOn()));
        }
        return new PublishedContent(about.get().body(), numbered);
    }

    private static List<GuestAnswer.AboutProject> named(List<Integer> numbers, List<ProjectResponse> published) {
        if (numbers == null) {
            return List.of();
        }
        return numbers.stream()
            .filter(Objects::nonNull)
            .filter(number -> number >= 1 && number <= published.size())
            .distinct()
            .limit(MAX_LINKED)
            .map(number -> published.get(number - 1))
            .map(project -> new GuestAnswer.AboutProject(project.id(), project.title()))
            .toList();
    }
}
