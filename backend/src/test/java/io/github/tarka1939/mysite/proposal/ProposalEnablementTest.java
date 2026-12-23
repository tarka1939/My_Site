package io.github.tarka1939.mysite.proposal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.boot.test.context.assertj.AssertableApplicationContext;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.mock.env.MockEnvironment;

import io.github.tarka1939.mysite.InMemoryRateLimiter;
import io.github.tarka1939.mysite.about.AboutPageService;
import io.github.tarka1939.mysite.project.ProjectService;

import jakarta.validation.Validator;

/** The flag, tested as configuration, on {@code AnalyticsEnablementTest}'s pattern. */
class ProposalEnablementTest {

    private static final List<Class<?>> GATED = List.of(
        ProposalService.class, ProposalController.class, AdminProposalController.class);

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
        .withUserConfiguration(GATED.toArray(Class<?>[]::new))
        .withBean(ContentProposalRepository.class, () -> mock(ContentProposalRepository.class))
        .withBean(ProjectService.class, () -> mock(ProjectService.class))
        .withBean(AboutPageService.class, () -> mock(AboutPageService.class))
        .withBean(InMemoryRateLimiter.class, () -> mock(InMemoryRateLimiter.class))
        .withBean(Validator.class, () -> mock(Validator.class));

    @Test
    void withNoConfigurationAtAll_noProposalBeanExists() {
        contextRunner.run(ProposalEnablementTest::assertNoneExist);
    }

    @ParameterizedTest
    @ValueSource(strings = {"false", "yes", "1"})
    void anythingButTrue_isOff(String value) {
        contextRunner.withPropertyValues("app.proposals.enabled=" + value).run(ProposalEnablementTest::assertNoneExist);
    }

    @ParameterizedTest
    @ValueSource(strings = {"true", "TRUE"})
    void trueInAnyCase_wiresEveryProposalBean(String value) {
        contextRunner.withPropertyValues("app.proposals.enabled=" + value).run(context -> {
            assertThat(context).hasNotFailed();
            for (Class<?> gated : GATED) {
                assertThat(context).hasSingleBean(gated);
            }
        });
    }

    /** A bean added to the package later without the flag fails here. */
    @Test
    void everyComponentInThePackageIsGatedAndListed() {
        ClassPathScanningCandidateComponentProvider scanner = new ClassPathScanningCandidateComponentProvider(
            true, new MockEnvironment().withProperty("app.proposals.enabled", "true"));
        Set<String> components = scanner.findCandidateComponents(ProposalEnablementTest.class.getPackageName())
            .stream()
            .map(BeanDefinition::getBeanClassName)
            .collect(Collectors.toSet());

        assertThat(components)
            .containsExactlyInAnyOrderElementsOf(GATED.stream().map(Class::getName).toList());
        for (Class<?> gated : GATED) {
            assertThat(gated.isAnnotationPresent(ConditionalOnProposalsEnabled.class)).as(gated.getName()).isTrue();
        }
    }

    private static void assertNoneExist(AssertableApplicationContext context) {
        assertThat(context).hasNotFailed();
        for (Class<?> gated : GATED) {
            assertThat(context).doesNotHaveBean(gated);
        }
    }
}
