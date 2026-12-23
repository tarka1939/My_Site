package io.github.tarka1939.mysite.curator;

import java.time.Duration;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

import com.anthropic.client.AnthropicClient;
import com.anthropic.client.okhttp.AnthropicOkHttpClient;

/** Switches scheduling on, which nothing else in the application uses, and builds the API client. */
@Configuration
@ConditionalOnCuratorEnabled
@EnableScheduling
class CuratorConfig {

    /** A draft takes Claude well under a minute. This only stops a dead connection holding the job. */
    private static final Duration TIMEOUT = Duration.ofMinutes(5);

    @Bean(destroyMethod = "close")
    AnthropicClient anthropicClient(@Value("${app.anthropic.api-key:}") String apiKey) {
        if (apiKey.isBlank() || apiKey.chars().anyMatch(c -> c <= ' ' || c > '~')) {
            throw new IllegalStateException(
                "app.curator.enabled is true but app.anthropic.api-key (ANTHROPIC_API_KEY) is missing, or has"
                    + " a space or a non-ASCII character in it. Set the key, or set app.curator.enabled=false.");
        }
        // Not fromEnv(): that would also accept credentials nobody configured for this.
        return AnthropicOkHttpClient.builder().apiKey(apiKey).timeout(TIMEOUT).build();
    }
}
