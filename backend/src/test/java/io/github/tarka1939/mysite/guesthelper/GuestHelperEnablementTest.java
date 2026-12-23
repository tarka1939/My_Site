package io.github.tarka1939.mysite.guesthelper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.mock.env.MockEnvironment;

import com.anthropic.client.AnthropicClient;

import io.github.tarka1939.mysite.AnthropicClientConfig;
import io.github.tarka1939.mysite.ClientIpHasher;
import io.github.tarka1939.mysite.InMemoryRateLimiter;
import io.github.tarka1939.mysite.about.AboutPageService;
import io.github.tarka1939.mysite.project.ProjectService;

import tools.jackson.databind.ObjectMapper;

/** The flag, tested as configuration, on {@code CuratorEnablementTest}'s pattern. */
class GuestHelperEnablementTest {

    private static final List<Class<?>> GATED =
        List.of(ClaudeAnswerer.class, GuestHelperService.class, GuestHelperController.class);

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
        .withUserConfiguration(GATED.toArray(Class<?>[]::new))
        .withUserConfiguration(GuestHelperStatusController.class, AnthropicClientConfig.class)
        .withBean(ObjectMapper.class, ObjectMapper::new)
        .withBean(InMemoryRateLimiter.class, () -> new InMemoryRateLimiter())
        .withBean(ClientIpHasher.class, () -> mock(ClientIpHasher.class))
        .withBean(ProjectService.class, () -> mock(ProjectService.class))
        .withBean(AboutPageService.class, () -> mock(AboutPageService.class));

    @ParameterizedTest
    @ValueSource(strings = {"", "false", "yes", "1"})
    void anythingButTrue_isOff_needsNoKey_andSaysItIsNotAvailable(String value) {
        runner.withPropertyValues("app.guest-helper.enabled=" + value).run(context -> {
            assertThat(context).hasNotFailed().doesNotHaveBean(AnthropicClient.class);
            for (Class<?> gated : GATED) {
                assertThat(context).doesNotHaveBean(gated);
            }
            assertThat(context.getBean(GuestHelperStatusController.class).getStatus().available()).isFalse();
        });
    }

    @Test
    void on_withAKey_starts_withoutTheCurator() {
        runner.withPropertyValues("app.guest-helper.enabled=TRUE", "app.anthropic.api-key=test-key").run(context -> {
            assertThat(context).hasNotFailed().hasSingleBean(AnthropicClient.class);
            assertThat(context.getBean(GuestHelperStatusController.class).getStatus().available()).isTrue();
        });
    }

    @Test
    void on_withNoKey_doesNotStart() {
        runner.withPropertyValues("app.guest-helper.enabled=true").run(context ->
            assertThat(context.getStartupFailure()).rootCause().hasMessageContaining("ANTHROPIC_API_KEY"));
    }

    /** A bean added to the package later without the flag fails here. */
    @Test
    void everyComponentInThePackageIsGated_exceptTheStatus() {
        Set<String> components = new ClassPathScanningCandidateComponentProvider(
                true, new MockEnvironment().withProperty("app.guest-helper.enabled", "true"))
            .findCandidateComponents(GuestHelperEnablementTest.class.getPackageName()).stream()
            .map(BeanDefinition::getBeanClassName)
            .filter(name -> !name.contains("Test"))
            .collect(Collectors.toSet());

        assertThat(components).containsExactlyInAnyOrderElementsOf(
            Stream.concat(GATED.stream(), Stream.of(GuestHelperStatusController.class)).map(Class::getName).toList());
        for (Class<?> gated : GATED) {
            assertThat(gated.isAnnotationPresent(ConditionalOnGuestHelperEnabled.class)).as(gated.getName()).isTrue();
        }
    }
}
