package io.github.tarka1939.mysite.guesthelper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.MediaType;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import com.anthropic.client.AnthropicClient;
import com.anthropic.client.okhttp.AnthropicOkHttpClient;
import com.sun.net.httpserver.HttpServer;

import io.github.tarka1939.mysite.TestPostgres;
import io.github.tarka1939.mysite.about.AboutPageService;
import io.github.tarka1939.mysite.project.LinkDto;
import io.github.tarka1939.mysite.project.ProjectService;
import io.github.tarka1939.mysite.project.ProjectWriteRequest;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * The question box over HTTP, with Anthropic played by a local server and the real SDK in between.
 * A fresh context per test, because the day's count lives in the service.
 */
@SpringBootTest(properties = {"app.guest-helper.enabled=true", "app.anthropic.api-key=test-key"})
@AutoConfigureMockMvc
@Testcontainers
@ActiveProfiles("test")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
@ExtendWith(OutputCaptureExtension.class)
class GuestHelperIntegrationTest {

    private static final String QUESTION = "Which project uses Kotlin?";
    private static final AtomicInteger NEXT_ADDRESS = new AtomicInteger(1);

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = TestPostgres.container();

    private static final HttpServer SERVER = startServer();
    private static final List<String> REQUESTS = new CopyOnWriteArrayList<>();
    private static volatile int claudeStatus;
    private static volatile String claudeBody;

    @TestConfiguration
    static class LocalAnthropic {

        @Bean
        @Primary
        AnthropicClient localAnthropic() {
            return AnthropicOkHttpClient.builder().apiKey("test-key").maxRetries(0)
                .baseUrl("http://localhost:" + SERVER.getAddress().getPort()).build();
        }
    }

    @Autowired
    private MockMvc mvc;
    @Autowired
    private ProjectService projects;
    @Autowired
    private AboutPageService about;
    @Autowired
    private ObjectMapper json;

    private UUID tool;

    @BeforeEach
    void onePublishedProjectAndOneDraft() {
        projects.listAllProjects(PageRequest.of(0, 50), List.of()).content()
            .forEach(existing -> projects.deleteProject(existing.id()));
        tool = create("Tool", true);
        create("Secret plan", false);
        about.replace("I build tools.");
        REQUESTS.clear();
        claudeStatus = 200;
        answer("Tool does.", 1);
    }

    @AfterAll
    static void stopServer() {
        SERVER.stop(0);
    }

    @Test
    void anAnswer_comesWithLinksToTheProjectsItNames_andNoOthers() throws Exception {
        answer("Tool \u2014 it does.", 1, 1, 0, 2, -1);
        ask(QUESTION)
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.answer").value("Tool - it does."))
            .andExpect(jsonPath("$.projects.length()").value(1))
            .andExpect(jsonPath("$.projects[0].id").value(tool.toString()))
            .andExpect(jsonPath("$.projects[0].title").value("Tool"));
    }

    @Test
    void claudeIsGivenThePublishedContentAndTheQuestion_andNothingElse() throws Exception {
        ask(QUESTION).andExpect(status().isOk());

        assertThat(REQUESTS).singleElement().asString().doesNotContain("Secret plan").doesNotContain("203.0.113.");
        JsonNode body = json.readTree(REQUESTS.getFirst());
        assertThat(body.path("model").stringValue()).isEqualTo("claude-haiku-5-5");
        assertThat(body.has("tools")).isFalse();
        assertThat(body.has("fallbacks")).as("a 400 on this model").isFalse();
        JsonNode content = body.path("messages").path(0).path("content");
        assertThat(content.path(0).has("cache_control")).isTrue();
        JsonNode published = json.readTree(content.path(0).path("text").stringValue());
        assertThat(published.path("aboutPage").stringValue()).isEqualTo("I build tools.");
        assertThat(published.path("projects").size()).isEqualTo(1);
        assertThat(published.path("projects").path(0).path("description").stringValue()).isEqualTo("Written in Kotlin.");
        assertThat(json.readTree(content.path(1).path("text").stringValue()).path("question").stringValue())
            .isEqualTo(QUESTION);
    }

    @Test
    void neitherTheQuestionNorTheAnswerIsLogged(CapturedOutput output) throws Exception {
        ask(QUESTION).andExpect(status().isOk());
        claudeBody = message("end_turn", "Tool does.");
        ask(QUESTION).andExpect(status().isServiceUnavailable());
        claudeStatus = 400;
        ask(QUESTION).andExpect(status().isServiceUnavailable());
        assertThat(output).contains("Guest helper").doesNotContain("Kotlin").doesNotContain("Tool does");
    }

    @Test
    void aBlankOrOverlongQuestion_isRefused_andCostsNothing() throws Exception {
        ask("  ").andExpect(status().isBadRequest());
        ask("x".repeat(501)).andExpect(status().isBadRequest());
        assertThat(REQUESTS).isEmpty();
    }

    @Test
    void aDeclinedQuestion_getsAPlainAnswer() throws Exception {
        claudeBody = message("refusal", "");
        ask(QUESTION).andExpect(status().isOk())
            .andExpect(jsonPath("$.answer").value(GuestHelperService.DECLINED))
            .andExpect(jsonPath("$.projects").isEmpty());
    }

    @Test
    void noUsableAnswer_isA503_withoutTheReason() throws Exception {
        for (String unusable : List.of(message("max_tokens", "{\"answer\":"), message("end_turn", "null"),
            message("end_turn", "{\"answer\":\" \",\"projects\":[]}"))) {
            claudeBody = unusable;
            ask(QUESTION).andExpect(status().isServiceUnavailable());
        }
        claudeStatus = 529;
        ask(QUESTION).andExpect(status().isServiceUnavailable())
            .andExpect(jsonPath("$.detail").value("No answer could be written just now. Please try again in a moment."));
        assertThat(REQUESTS).as("no retries").hasSize(4);
    }

    @Test
    void oneVisitorHasTheirOwnLimit() throws Exception {
        for (int i = 0; i < GuestHelperService.MAX_PER_VISITOR; i++) {
            askFrom("203.0.113.250", QUESTION).andExpect(status().isOk());
        }
        askFrom("203.0.113.250", QUESTION).andExpect(status().isTooManyRequests());
        ask(QUESTION).andExpect(status().isOk());
    }

    @Test
    void theSiteHasADailyLimit_andThenSaysItIsNotAvailable() throws Exception {
        mvc.perform(get("/api/v1/guest-helper")).andExpect(status().isOk()).andExpect(jsonPath("$.available").value(true));
        for (int i = 0; i < GuestHelperService.MAX_PER_DAY; i++) {
            ask(QUESTION).andExpect(status().isOk());
        }
        ask(QUESTION).andExpect(status().isTooManyRequests());
        assertThat(REQUESTS).hasSize(GuestHelperService.MAX_PER_DAY);
        mvc.perform(get("/api/v1/guest-helper")).andExpect(jsonPath("$.available").value(false));
    }

    // ---- Helpers ----

    private UUID create(String title, boolean published) {
        return projects.createProject(new ProjectWriteRequest(title, "Written in Kotlin.",
            List.of(new LinkDto("Repo", "https://example.com/r")), null, List.of("kotlin"),
            null, null, published, null, null)).id();
    }

    /** From an address of its own, so that only the test of the visitor's limit meets it. */
    private ResultActions ask(String question) throws Exception {
        return askFrom("203.0.113." + NEXT_ADDRESS.getAndUpdate(last -> last % 200 + 1), question);
    }

    private ResultActions askFrom(String address, String question) throws Exception {
        return mvc.perform(post("/api/v1/guest-helper/questions")
            .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("question", question)))
            .with(request -> {
                request.setRemoteAddr(address);
                return request;
            }));
    }

    private void answer(String text, Integer... numbers) {
        claudeBody = message("end_turn", json.writeValueAsString(Map.of("answer", text, "projects", List.of(numbers))));
    }

    private String message(String stopReason, String text) {
        return json.writeValueAsString(Map.of(
            "id", "msg_test", "type", "message", "role", "assistant", "model", "claude-haiku-5-5",
            "content", List.of(
                Map.of("type", "thinking", "thinking", "", "signature", "s"), Map.of("type", "text", "text", text)),
            "stop_reason", stopReason, "usage", Map.of("input_tokens", 10, "output_tokens", 5)));
    }

    private static HttpServer startServer() {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
            server.createContext("/v1/messages", exchange -> {
                REQUESTS.add(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
                byte[] bytes = claudeBody.getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(claudeStatus, bytes.length);
                try (exchange) {
                    exchange.getResponseBody().write(bytes);
                }
            });
            server.start();
            return server;
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }
}
