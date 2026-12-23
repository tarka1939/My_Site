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

    /** Room for the longest answer allowed. Nobody waits for it, and nothing else uses the job's thread. */
    private static final Duration TIMEOUT = Duration.ofMinutes(10);

    @Bean(destroyMethod = "close")
    AnthropicClient anthropicClient(@Value("${app.anthropic.api-key:}") String apiKey) {
        if (apiKey.isBlank() || apiKey.chars().anyMatch(c -> c <= ' ' || c > '~')) {
            throw new IllegalStateException(
                "app.curator.enabled is true but app.anthropic.api-key (ANTHROPIC_API_KEY) is missing, or has"
                    + " a space or a non-ASCII character in it. Set the key, or set app.curator.enabled=false.");
        }
        // Not fromEnv(): that would also accept credentials nobody configured for this.
        // No retries: the queue has its own, a day apart, and one run is to be one request.
        return AnthropicOkHttpClient.builder().apiKey(apiKey).timeout(TIMEOUT).maxRetries(0).build();
    }
}
