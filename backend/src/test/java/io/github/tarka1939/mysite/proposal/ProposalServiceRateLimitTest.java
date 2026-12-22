package io.github.tarka1939.mysite.proposal;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

import java.time.Duration;

import org.junit.jupiter.api.Test;

import io.github.tarka1939.mysite.InMemoryRateLimiter;
import io.github.tarka1939.mysite.RateLimitExceededException;
import io.github.tarka1939.mysite.about.AboutPageService;
import io.github.tarka1939.mysite.project.ProjectService;

import jakarta.validation.Validator;

class ProposalServiceRateLimitTest {

    @Test
    void pastTheLimit_aSubmissionIsRefusedBeforeAnythingIsReadOrWritten() {
        ContentProposalRepository repository = mock(ContentProposalRepository.class);
        ProjectService projects = mock(ProjectService.class);
        AboutPageService about = mock(AboutPageService.class);
        InMemoryRateLimiter limiter = new InMemoryRateLimiter();
        for (int i = 0; i < ProposalService.MAX_SUBMISSIONS; i++) {
            limiter.tryAcquire("proposals:submit", ProposalService.MAX_SUBMISSIONS, Duration.ofHours(1));
        }
        ProposalService service = new ProposalService(repository, projects, about, limiter, mock(Validator.class));

        assertThatThrownBy(() -> service.submit(
            new ProposalSubmission("curator", "why", null, ProposalContent.ofAbout("text"))))
            .isInstanceOf(RateLimitExceededException.class);
        verifyNoInteractions(repository, projects, about);
    }
}
