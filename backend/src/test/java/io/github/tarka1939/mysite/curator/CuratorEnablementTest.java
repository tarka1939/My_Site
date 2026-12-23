package io.github.tarka1939.mysite.curator;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.env.MockEnvironment;

import io.github.tarka1939.mysite.AnthropicClientConfig;
import io.github.tarka1939.mysite.about.AboutPageService;
import io.github.tarka1939.mysite.githubsync.GithubSyncPolicy;
import io.github.tarka1939.mysite.project.ProjectService;
import io.github.tarka1939.mysite.project.TagService;
import io.github.tarka1939.mysite.proposal.ProposalService;

import tools.jackson.databind.ObjectMapper;

/** The flag, tested as configuration, on {@code ProposalEnablementTest}'s pattern. */
class CuratorEnablementTest {

    private static final List<Class<?>> GATED = List.of(
        CuratorConfig.class, CuratorTaskStore.class, GithubReadmeClient.class, ClaudeCurator.class,
        CuratorService.class);

    private final ApplicationContextRunner curatorAlone = new ApplicationContextRunner()
        .withUserConfiguration(GATED.toArray(Class<?>[]::new))
        .withUserConfiguration(AnthropicClientConfig.class)
        .withBean(JdbcClient.class, () -> mock(JdbcClient.class))
        .withBean(ObjectMapper.class, ObjectMapper::new)
        .withBean(ProjectService.class, () -> mock(ProjectService.class))
        .withBean(TagService.class, () -> mock(TagService.class))
        .withBean(AboutPageService.class, () -> mock(AboutPageService.class));

    // Each needs its own flag too: the condition on the class holds for withBean as well.
    private final ApplicationContextRunner withSync = curatorAlone
        .withPropertyValues("app.github-sync.enabled=true")
        .withBean(GithubSyncPolicy.class, () -> mock(GithubSyncPolicy.class));

    private final ApplicationContextRunner withBoth = withSync
        .withPropertyValues("app.proposals.enabled=true")
        .withBean(ProposalService.class, () -> mock(ProposalService.class));

    @ParameterizedTest
    @ValueSource(strings = {"", "false", "yes", "1"})
    void anythingButTrue_isOff_andNeedsNoKey(String value) {
        curatorAlone.withPropertyValues("app.curator.enabled=" + value).run(context -> {
            assertThat(context).hasNotFailed();
            for (Class<?> gated : GATED) {
                assertThat(context).doesNotHaveBean(gated);
            }
        });
    }

    @Test
    void withNoConfigurationAtAll_isOff() {
        curatorAlone.run(context -> assertThat(context).hasNotFailed().doesNotHaveBean(CuratorService.class));
    }

    @Test
    void on_withEverythingItNeeds_starts() {
        withBoth.withPropertyValues("app.curator.enabled=TRUE", "app.anthropic.api-key=test-key").run(context -> {
            assertThat(context).hasNotFailed();
            for (Class<?> gated : GATED) {
                assertThat(context).hasSingleBean(gated);
            }
        });
    }

    @ParameterizedTest
    @ValueSource(strings = {"", " ", "a key", "key\u2014"})
    void on_withNoUsableKey_doesNotStart_andDoesNotPrintIt(String key) {
        withBoth.withPropertyValues("app.curator.enabled=true", "app.anthropic.api-key=" + key).run(context -> {
            assertThat(context).hasFailed();
            assertThat(context.getStartupFailure()).rootCause().hasMessageContaining("ANTHROPIC_API_KEY");
            if (!key.isBlank()) {
                assertThat(context.getStartupFailure()).rootCause().message().doesNotContain(key);
            }
        });
    }

    @Test
    void on_withoutGithubSync_orWithoutTheInbox_doesNotStart_andSaysWhich() {
        String[] on = {"app.curator.enabled=true", "app.anthropic.api-key=test-key"};
        curatorAlone.withPropertyValues(on).run(context -> assertThat(context.getStartupFailure())
            .rootCause().hasMessageContaining("GITHUB_SYNC_ENABLED"));
        withSync.withPropertyValues(on).run(context -> assertThat(context.getStartupFailure())
            .rootCause().hasMessageContaining("PROPOSALS_ENABLED"));
    }

    /** A bean added to the package later without the flag fails here. */
    @Test
    void everyComponentInThePackageIsGatedAndListed() {
        Set<String> components = new ClassPathScanningCandidateComponentProvider(
                true, new MockEnvironment().withProperty("app.curator.enabled", "true"))
            .findCandidateComponents(CuratorEnablementTest.class.getPackageName()).stream()
            .map(BeanDefinition::getBeanClassName)
            .filter(name -> !name.contains("Test"))
            .collect(Collectors.toSet());

        assertThat(components).containsExactlyInAnyOrderElementsOf(GATED.stream().map(Class::getName).toList());
        for (Class<?> gated : GATED) {
            assertThat(gated.isAnnotationPresent(ConditionalOnCuratorEnabled.class)).as(gated.getName()).isTrue();
        }
    }
}
