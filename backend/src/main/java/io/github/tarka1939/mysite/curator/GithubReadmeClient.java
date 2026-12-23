package io.github.tarka1939.mysite.curator;

import java.io.IOException;
import java.io.InputStream;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Optional;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/**
 * Reads a public repository's README from GitHub, with no credentials. That is deliberate: a private
 * repository answers 404 here whatever the rest of the code believes about it.
 */
@Component
@ConditionalOnCuratorEnabled
class GithubReadmeClient {

    /** Far beyond any README worth summarising. It bounds memory, and what one run can cost. */
    static final int MAX_BYTES = 100_000;

    private final RestClient restClient;

    @Autowired
    GithubReadmeClient() {
        this("https://api.github.com");
    }

    /** For tests. Not configurable, for {@code ResendEmailClient}'s reason. */
    GithubReadmeClient(String baseUrl) {
        // A renamed repository answers with a redirect. NORMAL never follows one from https to http.
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build());
        factory.setReadTimeout(Duration.ofSeconds(15));
        this.restClient = RestClient.builder()
            .baseUrl(baseUrl)
            .requestFactory(factory)
            .defaultHeader("User-Agent", "portfolio-site-curator")
            .build();
    }

    /**
     * @param repoFullName {@code owner/name}
     * @return the README's text, cut at {@link #MAX_BYTES}, or empty when there is none to read
     * @throws org.springframework.web.client.RestClientException if GitHub could not be asked
     */
    Optional<String> read(String repoFullName) {
        String[] parts = repoFullName.split("/", 2);
        return restClient.get()
            .uri("/repos/{owner}/{name}/readme", parts[0], parts[1])
            .header("Accept", "application/vnd.github.raw+json")
            .exchange((request, response) -> {
                if (response.getStatusCode().isSameCodeAs(HttpStatus.NOT_FOUND)) {
                    return Optional.empty();
                }
                if (!response.getStatusCode().is2xxSuccessful()) {
                    throw response.createException();
                }
                return Optional.of(text(response.getBody())).filter(text -> !text.isBlank());
            });
    }

    private static String text(InputStream body) throws IOException {
        return new String(body.readNBytes(MAX_BYTES), StandardCharsets.UTF_8);
    }
}
