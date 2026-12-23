package io.github.tarka1939.mysite;

import java.time.Duration;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.AnyNestedCondition;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Configuration;

import com.anthropic.client.AnthropicClient;
import com.anthropic.client.okhttp.AnthropicOkHttpClient;

/** The one Anthropic API client, for the features that ask Claude. Exists only while one is on. */
@Configuration
@Conditional(AnthropicClientConfig.AnyFeatureOn.class)
public class AnthropicClientConfig {

    /** Room for the curator's longest answer. The guest helper, where a visitor waits, sets its own. */
    private static final Duration TIMEOUT = Duration.ofMinutes(10);

    @Bean(destroyMethod = "close")
    AnthropicClient anthropicClient(@Value("${app.anthropic.api-key:}") String apiKey) {
        if (apiKey.isBlank() || apiKey.chars().anyMatch(c -> c <= ' ' || c > '~')) {
            throw new IllegalStateException(
                "app.curator.enabled or app.guest-helper.enabled is true but app.anthropic.api-key"
                    + " (ANTHROPIC_API_KEY) is missing, or has a space or a non-ASCII character in it."
                    + " Set the key, or switch both features off.");
        }
        // Not fromEnv(): that would also accept credentials nobody configured for this.
        // No retries: each feature bounds its spending by counting calls, and one call is to be one request.
        return AnthropicOkHttpClient.builder().apiKey(apiKey).timeout(TIMEOUT).maxRetries(0).build();
    }

    static class AnyFeatureOn extends AnyNestedCondition {

        AnyFeatureOn() {
            super(ConfigurationPhase.REGISTER_BEAN);
        }

        @ConditionalOnProperty(prefix = "app.curator", name = "enabled", havingValue = "true")
        static class Curator {
        }

        @ConditionalOnProperty(prefix = "app.guest-helper", name = "enabled", havingValue = "true")
        static class GuestHelper {
        }
    }
}
