package io.github.tarka1939.mysite.curator;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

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
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import com.anthropic.client.AnthropicClient;
import com.anthropic.client.okhttp.AnthropicOkHttpClient;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import io.github.tarka1939.mysite.TestPostgres;
import io.github.tarka1939.mysite.about.AboutPageService;
import io.github.tarka1939.mysite.githubsync.GithubSyncService;
import io.github.tarka1939.mysite.project.LinkDto;
import io.github.tarka1939.mysite.project.ProjectResponse;
import io.github.tarka1939.mysite.project.ProjectService;
import io.github.tarka1939.mysite.project.ProjectWriteRequest;
import io.github.tarka1939.mysite.proposal.ProposalContent;
import io.github.tarka1939.mysite.proposal.ProposalResponse;
import io.github.tarka1939.mysite.proposal.ProposalService;
import io.github.tarka1939.mysite.proposal.ProposalStatus;
import io.github.tarka1939.mysite.proposal.ProposedProject;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * From an accepted delivery to a proposal in the inbox, with GitHub and Anthropic played by one local
 * server. The real SDK builds the requests and reads the answers.
 *
 * <p>The context is closed afterwards, so its scheduled job does not outlive the database.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE, properties = {
    "app.github-sync.enabled=true",
    "app.github-sync.webhook-secret=integration-test-github-webhook-secret",
    "app.github-sync.synced-repositories=someone/tool",
    "app.proposals.enabled=true",
    "app.proposals.submission-key=test-only-proposal-key-0123456789abcdef",
    "app.curator.enabled=true",
    "app.anthropic.api-key=test-key"
})
@Testcontainers
@ActiveProfiles("test")
@DirtiesContext
@ExtendWith(OutputCaptureExtension.class)
class CuratorIntegrationTest {

    private static final String REPO = "someone/tool";
    private static final String README = "# Tool\nIt sorts. See https://example.com/manual for more.";
    private static final String ABOUT = "Hello.\n\n## Selected projects\n\n- Tool - it counts.\n";

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = TestPostgres.container();

    private static final HttpServer SERVER = startServer();
    private static final List<String> README_REQUESTS = new CopyOnWriteArrayList<>();
    private static final List<Sent> CLAUDE_REQUESTS = new CopyOnWriteArrayList<>();
    private static volatile int readmeStatus;
    private static volatile String readme;
    private static volatile int claudeStatus;
    private static volatile String claudeBody;
    /** What the owner does while Claude is answering. */
    private static volatile Runnable duringTheCall;

    record Sent(String beta, String body) {
    }

    @TestConfiguration
    static class LocalServices {

        @Bean
        @Primary
        GithubReadmeClient localReadmes() {
            return new GithubReadmeClient(url());
        }

        @Bean
        @Primary
        AnthropicClient localAnthropic() {
            return AnthropicOkHttpClient.builder().apiKey("test-key").baseUrl(url()).maxRetries(0).build();
        }

        private static String url() {
            return "http://localhost:" + SERVER.getAddress().getPort();
        }
    }

    @Autowired
    private GithubSyncService sync;
    @Autowired
    private CuratorService curator;
    @Autowired
    private ProjectService projects;
    @Autowired
    private ProposalService proposals;
    @Autowired
    private AboutPageService about;
    @Autowired
    private JdbcClient jdbc;
    @Autowired
    private ObjectMapper json;

    private UUID project;

    @BeforeEach
    void oneLiveProject() {
        jdbc.sql("DELETE FROM content_proposal").update();
        projects.listAllProjects(PageRequest.of(0, 50), List.of()).content()
            .forEach(existing -> projects.deleteProject(existing.id()));
        project = create(true);
        about.replace(ABOUT);
        README_REQUESTS.clear();
        CLAUDE_REQUESTS.clear();
        readmeStatus = 200;
        readme = README;
        claudeStatus = 200;
        duringTheCall = () -> { };
        answer(null, null);
    }

    @AfterAll
    static void stopServer() {
        SERVER.stop(0);
    }

    // ---- What queues a run ----

    @Test
    void aReadmePush_isReadOnceTheRepositoryHasBeenQuiet_andNotBefore() {
        push("README.md", false);
        curator.runDue();
        assertThat(README_REQUESTS).as("the quiet period").isEmpty();
        assertThat(dueIn()).isBetween(Duration.ofMinutes(14), Duration.ofMinutes(15));

        makeDue();
        curator.runDue();
        assertThat(README_REQUESTS).containsExactly("/repos/someone/tool/readme");

        curator.runDue();
        assertThat(CLAUDE_REQUESTS).as("one change, one run").hasSize(1);
    }

    @Test
    void aSecondChangeTheSameDay_waitsForTheNext() {
        push("README.md", false);
        makeDue();
        curator.runDue();

        push("README.md", false);

        assertThat(dueIn()).isBetween(Duration.ofHours(23), Duration.ofHours(24));
    }

    @Test
    void aPushThatLeavesTheReadmeAlone_queuesNothing() {
        push("src/Main.java", false);
        assertThat(queued()).isZero();
    }

    @Test
    void aPrivateRepository_isNeverQueued() {
        push("README.md", true);
        assertThat(queued()).isZero();
    }

    @Test
    void aRepositoryWithNoProjectYet_getsADraftAndARun_whateverThePushChanged() {
        projects.deleteProject(project);
        push("src/Main.java", false);
        project = projects.findIdByRepoFullName(REPO).orElseThrow();
        answer(text("Tool", "Sorts.", List.of("java"), List.of()), edit("it counts", "it sorts"));

        makeDue();
        curator.runDue();

        assertThat(pending()).as("no About edit for a draft").singleElement()
            .satisfies(p -> assertThat(p.projectId()).isEqualTo(project));
        assertThat(shown().path("aboutPage").isNull()).as("nor is the page shown").isTrue();
        assertThat(projects.getProject(project).published()).isFalse();
    }

    // ---- What is asked ----

    @Test
    void claudeIsAskedOnce_withNoTools_forTheFixedShape() {
        run();

        Sent sent = CLAUDE_REQUESTS.getFirst();
        JsonNode body = json.readTree(sent.body());
        assertThat(body.path("model").stringValue()).isEqualTo("claude-opus-5-6");
        assertThat(body.has("tools")).isFalse();
        assertThat(body.path("fallbacks").stringValue()).isEqualTo("default");
        assertThat(sent.beta()).contains("server-side-fallback-2026-07-01");
        assertThat(body.path("output_config").path("effort").stringValue()).isEqualTo("medium");
        assertThat(body.path("output_config").path("format").path("schema").path("required").toString())
            .isEqualTo("[\"about\",\"project\"]");
        assertThat(shown().path("readme").stringValue()).isEqualTo(README);
        assertThat(shown().path("project").path("title").stringValue()).isEqualTo("Tool");
        assertThat(shown().path("aboutPage").stringValue()).isEqualTo(ABOUT);
    }

    @Test
    void draftsAreNotNamedToClaude() {
        jdbc.sql("UPDATE project SET repo_full_name = NULL").update();
        projects.createProject(new ProjectWriteRequest("Secret plan", "d", null, null, List.of("java"),
            null, null, false, null, null));
        jdbc.sql("UPDATE project SET repo_full_name = ? WHERE id = ?").param(REPO).param(project).update();

        run();

        assertThat(CLAUDE_REQUESTS.getFirst().body()).doesNotContain("Secret plan");
    }

    @Test
    void anOverlongReadmeIsCut() {
        readme = "x".repeat(GithubReadmeClient.MAX_BYTES + 5_000);
        run();
        assertThat(shown().path("readme").stringValue()).hasSize(GithubReadmeClient.MAX_BYTES);
    }

    // ---- What is filed ----

    @Test
    void aChange_isFiledAsAProposalNamingOnlyWhatDiffers_andTheSiteStaysAsItIs() {
        ProjectResponse before = projects.getProject(project);
        answer(text("Tool", "It sorts \u2014 fast.", List.of("JAVA"), List.of(link("Repo", "https://example.com/r"))), null);

        run();

        ProposalResponse filed = pending().getFirst();
        assertThat(filed.source()).isEqualTo("curator");
        assertThat(filed.reason()).isEqualTo("The README changed.");
        assertThat(proposed(filed)).isEqualTo(new ProposalContent(
            new ProposedProject(null, "It sorts - fast.", null, null, null, null, null, null, null), null));
        assertThat(projects.getProject(project).description()).isEqualTo(before.description());
    }

    @Test
    void nothingToChange_filesNothing() {
        run();
        answer(text("Tool", "It counts.", List.of("java"), List.of(link("Repo", "https://example.com/r"))), null);
        jdbc.sql("DELETE FROM curator_task").update();
        run();

        assertThat(CLAUDE_REQUESTS).hasSize(2);
        assertThat(pending()).isEmpty();
    }

    @Test
    void addressesTheRepositoryOrTheSiteAlreadyHave_areKept() {
        answer(text("Tool", "It counts.", List.of("java"), List.of(
            link("Repo", "https://example.com/r"),
            link("Manual", "https://example.com/manual"),
            link("Docs", "https://github.com/Someone/Tool/blob/main/docs/A.md"))), null);
        run();
        assertThat(proposed(pending().getFirst()).project().links()).extracting(LinkDto::label)
            .containsExactly("Repo", "Manual", "Docs");
    }

    @Test
    void anUnknownAddress_leavesItsFieldAsItIs_andTheRestIsStillFiled() {
        answer(text("Tool 2", "See [this](https://evil.example/x).", List.of("java"),
            List.of(link("Made up", "https://evil.example/x"))), edit("it counts", "[it](//evil.example)"));
        run();
        assertThat(pending()).hasSize(1);
        assertThat(proposed(pending().getFirst()).project()).isEqualTo(
            new ProposedProject("Tool 2", null, null, null, null, null, null, null, null));
    }

    @Test
    void aProjectEditedDuringTheCall_isNotOverwritten_butTriedAgain() {
        answer(text("Tool", "It sorts.", List.of("java"), List.of()), null);
        duringTheCall = () -> jdbc.sql("UPDATE project SET description = 'Edited.' WHERE id = ?").param(project).update();
        run();
        assertThat(pending()).isEmpty();
        assertThat(dueCount()).isEqualTo(1);
    }

    @Test
    void anAboutPageEditedDuringTheCall_keepsThatEdit() {
        answer(null, edit("it counts", "it sorts"));
        duringTheCall = () -> about.replace(ABOUT.replace("Hello.", "Welcome."));
        run();
        assertThat(proposed(pending().getFirst()).aboutBody())
            .isEqualTo(ABOUT.replace("Hello.", "Welcome.").replace("it counts", "it sorts"));
    }

    @Test
    void anAboutEdit_replacesItsPassageAndNothingElse() {
        answer(null, edit("it counts", "it sorts"));
        run();
        assertThat(proposed(pending().getFirst()).aboutBody()).isEqualTo(ABOUT.replace("it counts", "it sorts"));
        assertThat(about.get().body()).isEqualTo(ABOUT);
    }

    @Test
    void anAboutEditWhosePassageIsMissingOrRepeated_isDropped() {
        for (String find : List.of("not there", "l", "")) {
            answer(null, edit(find, "x"));
            jdbc.sql("DELETE FROM curator_task").update();
            run();
        }
        assertThat(CLAUDE_REQUESTS).hasSize(3);
        assertThat(pending()).isEmpty();
    }

    @Test
    void textTheSiteWouldRefuse_isDropped_andNotPaidForAgain() {
        answer(text("t".repeat(300), "d", List.of("java"), List.of()), null);
        run();
        assertThat(pending()).isEmpty();
        assertThat(dueCount()).isZero();
    }

    // ---- When it cannot ----

    @Test
    void anApiFailure_isTriedAgainTomorrow_threeTimesAtMost(CapturedOutput output) {
        claudeStatus = 500;
        run();
        assertThat(dueIn()).isBetween(Duration.ofHours(23), Duration.ofHours(24));

        for (int i = 0; i < 2; i++) {
            makeDue();
            curator.runDue();
        }
        assertThat(CLAUDE_REQUESTS).hasSize(3);
        assertThat(dueCount()).isZero();
        assertThat(output).contains("gave up").doesNotContain("test-key").doesNotContain("It sorts.");
    }

    @Test
    void aRefusal_isNotTriedAgain_andAnUnfinishedAnswerIs() {
        claudeBody = message("refusal", "");
        run();
        assertThat(dueCount()).isZero();

        claudeBody = message("max_tokens", "{\"project\":");
        jdbc.sql("DELETE FROM curator_task").update();
        run();
        assertThat(dueCount()).isEqualTo(1);
        assertThat(pending()).isEmpty();
    }

    @Test
    void aMissingReadme_costsNothing() {
        readmeStatus = 404;
        run();
        assertThat(CLAUDE_REQUESTS).isEmpty();
        assertThat(dueCount()).isZero();
    }

    @Test
    void whenGithubFails_claudeIsNotAsked_andItIsTriedAgain() {
        readmeStatus = 403;
        run();
        assertThat(CLAUDE_REQUESTS).isEmpty();
        assertThat(dueCount()).isEqualTo(1);
    }

    @Test
    void aProjectMovedToARepositoryOffTheAllowlist_isNotRead() {
        push("README.md", false);
        jdbc.sql("UPDATE project SET repo_full_name = 'someone/other' WHERE id = ?").param(project).update();
        makeDue();
        curator.runDue();
        assertThat(README_REQUESTS).isEmpty();
    }

    // ---- Helpers ----

    private UUID create(boolean published) {
        return projects.createProject(new ProjectWriteRequest("Tool", "It counts.",
            List.of(new LinkDto("Repo", "https://example.com/r")), null, List.of("java"),
            null, null, published, null, REPO)).id();
    }

    /** A push that changes the README, made due at once, and the job run. */
    private void run() {
        push("README.md", false);
        makeDue();
        curator.runDue();
    }

    private void push(String file, boolean isPrivate) {
        sync.accept(UUID.randomUUID().toString(), "push", json.writeValueAsBytes(Map.of(
            "ref", "refs/heads/main",
            "commits", List.of(Map.of("added", List.of(), "modified", List.of(file), "removed", List.of())),
            "repository", Map.of("full_name", REPO, "default_branch", "main", "private", isPrivate))));
    }

    private void makeDue() {
        jdbc.sql("UPDATE curator_task SET due_at = now() - interval '1 second' WHERE due_at IS NOT NULL").update();
    }

    private Duration dueIn() {
        return Duration.between(Instant.now(), jdbc.sql("SELECT due_at FROM curator_task")
            .query(OffsetDateTime.class).single().toInstant());
    }

    private int queued() {
        return jdbc.sql("SELECT count(*) FROM curator_task").query(Integer.class).single();
    }

    private int dueCount() {
        return jdbc.sql("SELECT count(due_at) FROM curator_task").query(Integer.class).single();
    }

    private List<ProposalResponse> pending() {
        return proposals.list(ProposalStatus.PENDING, PageRequest.of(0, 20)).content();
    }

    private ProposalContent proposed(ProposalResponse proposal) {
        return proposals.get(proposal.id()).proposed();
    }

    /** What Claude was shown, unpacked from the last request. */
    private JsonNode shown() {
        JsonNode content = json.readTree(CLAUDE_REQUESTS.getLast().body()).path("messages").path(0).path("content");
        return json.readTree(content.isString() ? content.stringValue() : content.path(0).path("text").stringValue());
    }

    private static Map<String, Object> text(String title, String description, List<String> tags, List<?> links) {
        return Map.of("reason", "The README changed.", "title", title, "description", description,
            "tags", tags, "links", links, "featured", false);
    }

    private static Map<String, String> link(String label, String url) {
        return Map.of("label", label, "url", url);
    }

    private static Map<String, Object> edit(String find, String replace) {
        return Map.of("reason", "It sorts now.", "find", find, "replace", replace);
    }

    private void answer(Map<String, Object> projectText, Map<String, Object> aboutEdit) {
        Map<String, Object> draft = new HashMap<>();
        draft.put("project", projectText);
        draft.put("about", aboutEdit);
        claudeBody = message("end_turn", json.writeValueAsString(draft));
    }

    private String message(String stopReason, String text) {
        List<Object> content = new ArrayList<>();
        content.add(Map.of("type", "thinking", "thinking", "", "signature", "s"));
        content.add(Map.of("type", "text", "text", text));
        return json.writeValueAsString(Map.of(
            "id", "msg_test", "type", "message", "role", "assistant", "model", "claude-opus-5-6",
            "content", content, "stop_reason", stopReason,
            "usage", Map.of("input_tokens", 10, "output_tokens", 5)));
    }

    private static HttpServer startServer() {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
            server.createContext("/repos/", exchange -> {
                README_REQUESTS.add(exchange.getRequestURI().getPath());
                respond(exchange, readmeStatus, "text/plain", readme);
            });
            server.createContext("/v1/messages", exchange -> {
                CLAUDE_REQUESTS.add(new Sent(
                    String.join(",", exchange.getRequestHeaders().getOrDefault("anthropic-beta", List.of())),
                    new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8)));
                duringTheCall.run();
                respond(exchange, claudeStatus, "application/json", claudeBody);
            });
            server.start();
            return server;
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void respond(HttpExchange exchange, int status, String type, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", type);
        exchange.sendResponseHeaders(status, bytes.length);
        try (exchange) {
            exchange.getResponseBody().write(bytes);
        }
    }
}
