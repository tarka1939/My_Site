package io.github.tarka1939.mysite.proposal;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import io.github.tarka1939.mysite.TestPostgres;
import io.github.tarka1939.mysite.auth.AdminUserRepository;
import io.github.tarka1939.mysite.project.GithubRepositoryMetadata;
import io.github.tarka1939.mysite.project.ProjectService;

/**
 * The review inbox over HTTP against real Postgres (#356): what the key opens, what a proposal
 * leaves alone, and that approval writes exactly once, only onto the content it was written for.
 *
 * <p>Each test uses its own project and its own {@code source}. The About tests share the one page,
 * so each sets the body it starts from. The whole class shares one limit of 60 submissions.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
    "app.proposals.enabled=true",
    "app.proposals.submission-key=" + ProposalTestSupport.KEY
})
@Testcontainers
@ActiveProfiles("test")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ProposalIntegrationTest {

    private static final String INBOX = "/api/v1/admin/proposals";

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = TestPostgres.container();

    @LocalServerPort
    private int port;

    @Autowired
    private AdminUserRepository admins;

    @Autowired
    private PasswordEncoder encoder;

    @Autowired
    private JdbcClient jdbc;

    @Autowired
    private ProjectService projectService;

    private ProposalTestSupport http;

    @BeforeAll
    void logIn() {
        http = new ProposalTestSupport(port, admins, encoder);
    }

    // ---- The key ----

    @Test
    void withoutTheKey_aSubmissionIs401_evenForTheAdminAndBeforeTheBodyIsRead() {
        HttpHeaders json = new HttpHeaders();
        json.setContentType(MediaType.APPLICATION_JSON);
        // Malformed on purpose: a 400 would mean the body was parsed for a caller with no key.
        assertThat(http.call(HttpMethod.POST, "/api/v1/proposals", json, "{not json").getStatusCode())
            .isEqualTo(HttpStatus.UNAUTHORIZED);

        HttpHeaders wrong = ProposalTestSupport.keyHeaders(ProposalTestSupport.KEY + "x");
        ResponseEntity<Map<String, Object>> refused =
            http.call(HttpMethod.POST, "/api/v1/proposals", wrong, about("wrong-key", "x"));
        assertThat(refused.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(refused.getBody()).isNull();

        assertThat(http.asAdmin(HttpMethod.POST, "/api/v1/proposals", about("admin", "x")).getStatusCode())
            .isEqualTo(HttpStatus.FORBIDDEN);
    }

    @Test
    void theKeyOpensNothingElse() {
        UUID project = createProject("Key reach", true);
        UUID proposal = submit(change(project, "key-reach", Map.of("title", "Key reach 2")));

        for (String path : List.of(INBOX, INBOX + "/" + proposal, "/api/v1/admin/projects", "/api/v1/proposals",
            "/api/v1/proposals/" + proposal)) {
            assertThat(http.withKey(HttpMethod.GET, path, null).getStatusCode())
                .as("GET " + path).isEqualTo(HttpStatus.UNAUTHORIZED);
        }
        for (String path : List.of(INBOX + "/" + proposal + "/approve", INBOX + "/" + proposal + "/reject",
            "/api/v1/projects", "/api/v1/proposals/")) {
            assertThat(http.withKey(HttpMethod.POST, path, Map.of("publish", true)).getStatusCode())
                .as("POST " + path).isEqualTo(HttpStatus.UNAUTHORIZED);
        }
        assertThat(http.withKey(HttpMethod.PUT, "/api/v1/about", Map.of("body", "x")).getStatusCode())
            .isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(project(project)).containsEntry("title", "Key reach");
    }

    @Test
    void theAnswerToASubmissionIsAnIdAndAStatusOnly() {
        ResponseEntity<Map<String, Object>> response = http.withKey(HttpMethod.POST, "/api/v1/proposals",
            change(createProject("Receipt", true), "receipt", Map.of("title", "Receipt 2")));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(response.getBody()).containsOnlyKeys("id", "status").containsEntry("status", "PENDING");
    }

    // ---- Changing a project ----

    @Test
    void aProposalChangesNothingUntilApproved_andThenOnlyTheFieldsItNames() {
        UUID project = createProject("Before", true);
        Map<String, Object> before = project(project);
        UUID id = submit(change(project, "fields", Map.of(
            "title", "After", "startedOn", "2026-02-03", "tags", List.of("Zig", "Ada"))));
        assertThat(project(project)).isEqualTo(before);

        Map<String, Object> detail = http.asAdmin(HttpMethod.GET, INBOX + "/" + id, null).getBody();
        assertThat(detail).containsEntry("stale", false).containsEntry("published", true);
        assertThat(map(map(detail, "current"), "project")).containsEntry("title", "Before");
        assertThat(map(map(detail, "proposed"), "project"))
            .containsEntry("title", "After").containsEntry("description", null);
        assertThat(map(detail, "proposal")).containsEntry("targetTitle", "Before");

        ResponseEntity<Map<String, Object>> approved = approve(id, true);
        assertThat(approved.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(approved.getBody()).containsEntry("status", "APPROVED");
        assertThat(approved.getBody().get("decidedAt")).isNotNull();

        Map<String, Object> after = project(project);
        assertThat(after).containsEntry("title", "After").containsEntry("startedOn", "2026-02-03");
        for (String untouched : List.of("description", "links", "images", "completedOn", "featured", "published")) {
            assertThat(after.get(untouched)).as(untouched).isEqualTo(before.get(untouched));
        }
        assertThat(tagNames(after)).containsExactlyInAnyOrder("Zig", "Ada");
    }

    @Test
    void theAdminsEditIsWhatIsWritten_andTheProposalKeepsWhatWasProposed() {
        UUID project = createProject("Edited", true);
        UUID id = submit(change(project, "edited", Map.of("title", "Proposed title")));

        ResponseEntity<Map<String, Object>> approved = http.asAdmin(HttpMethod.POST, INBOX + "/" + id + "/approve",
            Map.of("publish", true, "content", Map.of("project", Map.of("title", "Edited title"))));

        assertThat(approved.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(project(project)).containsEntry("title", "Edited title");
        Map<String, Object> detail = http.asAdmin(HttpMethod.GET, INBOX + "/" + id, null).getBody();
        assertThat(map(map(detail, "proposed"), "project")).containsEntry("title", "Proposed title");
        assertThat(detail).as("a decided proposal is never stale").containsEntry("stale", false);
    }

    @Test
    void approvingWithoutPublish_leavesADraftADraft_andALiveProjectLive() {
        UUID draft = createProject("Draft stays", false);
        approve(submit(change(draft, "draft", Map.of("title", "Draft stays 2"))), false);
        assertThat(project(draft)).containsEntry("published", false).containsEntry("title", "Draft stays 2");

        UUID live = createProject("Live stays", true);
        approve(submit(change(live, "live", Map.of("title", "Live stays 2"))), false);
        assertThat(project(live)).containsEntry("published", true).containsEntry("title", "Live stays 2");
    }

    @Test
    void approvingWithPublish_putsADraftOnTheSite() {
        UUID draft = createProject("Goes live", false);
        approve(submit(change(draft, "goes-live", Map.of("title", "Goes live 2"))), true);
        assertThat(project(draft)).containsEntry("published", true);
    }

    // ---- New projects, and finding the existing one ----

    @Test
    void aProposalForANewProject_createsItOnApproval() {
        UUID id = submit(newProject("new-project", Map.of("title", "Brand new", "description", "Text",
            "tags", List.of("Java"), "repoFullName", "someone/brand-new")));
        assertThat(http.asAdmin(HttpMethod.GET, INBOX + "/" + id, null).getBody())
            .containsEntry("current", null).containsEntry("published", false);

        String projectId = (String) approve(id, false).getBody().get("projectId");

        assertThat(project(UUID.fromString(projectId)))
            .containsEntry("title", "Brand new")
            .containsEntry("repoFullName", "someone/brand-new")
            .containsEntry("published", false);
    }

    @Test
    void aRepositoryAProjectAlreadyTracks_findsThatProject_draftsIncludedAndInAnyCase() {
        UUID draft = projectService.syncFromGithub(new GithubRepositoryMetadata(
            "someone/synced", null, "main", false)).projectId();

        UUID id = submit(newProject("by-repo", Map.of("title", "Synced, described", "description", "Real text",
            "tags", List.of("Java"), "repoFullName", "Someone/Synced")));

        assertThat(map(http.asAdmin(HttpMethod.GET, INBOX + "/" + id, null).getBody(), "proposal"))
            .containsEntry("projectId", draft.toString());
        assertThat(approve(id, true).getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(project(draft)).containsEntry("title", "Synced, described").containsEntry("published", true);
    }

    @Test
    void twoNewProjectsFromOneSource_doNotReplaceEachOther() {
        UUID first = submit(newProject("two-new", Map.of("title", "One", "description", "1", "tags", List.of())));
        submit(newProject("two-new", Map.of("title", "Two", "description", "2", "tags", List.of())));
        assertThat(status(first)).isEqualTo("PENDING");
    }

    @Test
    void aNewerProposalForTheSameNewRepository_supersedesTheOlder_inAnyCase() {
        UUID older = submit(newRepository("daily", "someone/daily", "First"));
        UUID otherRepository = submit(newRepository("daily", "someone/other", "Other"));
        UUID otherSource = submit(newRepository("person", "someone/daily", "Mine"));
        UUID newer = submit(newRepository("daily", "Someone/Daily", "Second"));

        assertThat(status(older)).isEqualTo("SUPERSEDED");
        assertThat(status(otherRepository)).isEqualTo("PENDING");
        assertThat(status(otherSource)).isEqualTo("PENDING");
        assertThat(status(newer)).isEqualTo("PENDING");
    }

    /** Left pending, the older one could only ever fail: its repository is taken. */
    @Test
    void onceSyncCreatesTheProject_aNewerProposalStillSupersedesTheOneToAddIt() {
        UUID older = submit(newRepository("daily", "someone/arrives", "First"));
        UUID project = projectService.syncFromGithub(new GithubRepositoryMetadata(
            "someone/arrives", null, "main", false)).projectId();

        submit(change(project, "daily", Map.of("title", "Second")));

        assertThat(status(older)).isEqualTo("SUPERSEDED");
    }

    // ---- The About page ----

    @Test
    void anApprovedAboutProposal_replacesThePage() {
        http.asAdmin(HttpMethod.PUT, "/api/v1/about", Map.of("body", "Old text"));
        UUID id = submit(about("about", "New text"));
        assertThat(aboutBody()).isEqualTo("Old text");

        assertThat(approve(id, true).getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(aboutBody()).isEqualTo("New text");
    }

    // ---- Staleness, and deciding once ----

    @Test
    void editingTheProjectAfterwards_makesTheProposalStale_andApprovingItWritesNothing() {
        UUID project = createProject("Stale", true);
        UUID id = submit(change(project, "stale", Map.of("description", "From the proposal")));
        http.asAdmin(HttpMethod.PUT, "/api/v1/projects/" + project,
            Map.of("title", "Stale, renamed", "description", "By hand", "tags", List.of("Java")));

        assertThat(http.asAdmin(HttpMethod.GET, INBOX + "/" + id, null).getBody()).containsEntry("stale", true);
        assertThat(approve(id, true).getStatusCode()).isEqualTo(HttpStatus.CONFLICT);

        assertThat(project(project)).containsEntry("description", "By hand");
        assertThat(status(id)).isEqualTo("PENDING");
        assertThat(http.asAdmin(HttpMethod.POST, INBOX + "/" + id + "/reject", null).getStatusCode())
            .as("a stale proposal can still be cleared away").isEqualTo(HttpStatus.OK);
    }

    @Test
    void editingAFieldTheProposalDoesNotName_keepsBothChanges() {
        UUID project = createProject("Half", true);
        UUID id = submit(change(project, "half", Map.of("description", "From the proposal")));
        http.asAdmin(HttpMethod.PUT, "/api/v1/projects/" + project, Map.of(
            "title", "Half, renamed", "description", "Description", "tags", List.of("Java"), "featured", true));

        assertThat(http.asAdmin(HttpMethod.GET, INBOX + "/" + id, null).getBody()).containsEntry("stale", false);
        assertThat(approve(id, false).getStatusCode()).isEqualTo(HttpStatus.OK);

        assertThat(project(project))
            .containsEntry("title", "Half, renamed")
            .containsEntry("featured", true)
            .containsEntry("description", "From the proposal");
    }

    @Test
    void anAdminsEditOfAFieldThatChangedSince_isRefusedToo() {
        UUID project = createProject("Widened", true);
        UUID id = submit(change(project, "widened", Map.of("description", "From the proposal")));
        http.asAdmin(HttpMethod.PUT, "/api/v1/projects/" + project,
            Map.of("title", "Widened, renamed", "description", "Description", "tags", List.of("Java")));

        assertThat(http.asAdmin(HttpMethod.POST, INBOX + "/" + id + "/approve", Map.of("publish", false,
            "content", Map.of("project", Map.of("title", "Widened", "description", "Edited")))).getStatusCode())
            .isEqualTo(HttpStatus.CONFLICT);
        assertThat(project(project)).containsEntry("title", "Widened, renamed");
    }

    /** A push moves updated_at and nothing curated, and pushes are when proposals get written. */
    @Test
    void aGithubSyncAfterwards_doesNotMakeItStale() {
        UUID project = projectService.syncFromGithub(new GithubRepositoryMetadata(
            "someone/pushed", null, "main", false)).projectId();
        UUID id = submit(change(project, "pushed", Map.of("title", "Pushed", "tags", List.of("Java", "C"))));

        projectService.syncFromGithub(new GithubRepositoryMetadata(
            "someone/pushed", Instant.now(), "trunk", false));

        assertThat(approve(id, true).getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(project(project)).containsEntry("title", "Pushed").containsEntry("defaultBranch", "trunk");
    }

    @Test
    void aDecidedProposalCannotBeDecidedAgain() {
        UUID id = submit(change(createProject("Once", true), "once", Map.of("title", "Once 2")));
        assertThat(http.asAdmin(HttpMethod.POST, INBOX + "/" + id + "/reject", null).getBody())
            .containsEntry("status", "REJECTED");

        assertThat(approve(id, true).getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(http.asAdmin(HttpMethod.POST, INBOX + "/" + id + "/reject", null).getStatusCode())
            .isEqualTo(HttpStatus.CONFLICT);
    }

    /** Without the row lock each of these creates a project. */
    @Test
    void approvingOneNewProjectFromEightThreads_createsOneProject() throws Exception {
        UUID id = submit(newProject("race", Map.of("title", "Raced", "description", "d", "tags", List.of("Java"))));
        List<Callable<Integer>> clicks = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            clicks.add(() -> approve(id, true).getStatusCode().value());
        }
        List<Integer> statuses = new ArrayList<>();
        try (ExecutorService pool = Executors.newFixedThreadPool(8)) {
            for (Future<Integer> click : pool.invokeAll(clicks)) {
                statuses.add(click.get());
            }
        }

        assertThat(statuses).containsOnly(200, 409).containsOnlyOnce(200);
        assertThat(jdbc.sql("SELECT count(*) FROM project WHERE title = 'Raced'").query(Integer.class).single())
            .isEqualTo(1);
    }

    @Test
    void aNewerProposalFromTheSameSource_supersedesTheOlder_andAnotherSourcesStays() {
        UUID project = createProject("Superseded", true);
        UUID older = submit(change(project, "bot", Map.of("title", "First")));
        UUID other = submit(change(project, "person", Map.of("title", "Mine")));
        UUID newer = submit(change(project, "bot", Map.of("title", "Second")));

        assertThat(status(older)).isEqualTo("SUPERSEDED");
        assertThat(status(other)).isEqualTo("PENDING");
        assertThat(status(newer)).isEqualTo("PENDING");
        assertThat(approve(older, true).getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
    }

    @Test
    void aNewerAboutProposal_supersedesTheOlder() {
        http.asAdmin(HttpMethod.PUT, "/api/v1/about", Map.of("body", "Start"));
        UUID older = submit(about("about-bot", "First"));
        submit(about("about-bot", "Second"));
        assertThat(status(older)).isEqualTo("SUPERSEDED");
    }

    // ---- What is refused ----

    @Test
    void invalidContentIsRefusedWhenSubmitted_underTheFormsOwnFieldNames() {
        UUID project = createProject("Limits", true);
        assertRefused(change(project, "bad", Map.of("title", " ")), "title");
        assertRefused(change(project, "bad", Map.of("title", "x".repeat(201))), "title");
        assertRefused(change(project, "bad", Map.of("links", List.of(Map.of("label", "Repo", "url", "")))), "links[0].url");
        assertRefused(change(project, "bad", Map.of("repoFullName", "no-slash")), "repoFullName");
        assertRefused(newProject("bad", Map.of("title", "No tags key", "description", "d")), "tags");
        assertRefused(about("bad", "x".repeat(20001)), "body");
    }

    @Test
    void aSubmissionMustNameOneTarget_andChangeSomething() {
        UUID project = createProject("Shape", true);
        assertRefused(Map.of("source", "s", "reason", "r", "content", Map.of()), "content");
        assertRefused(Map.of("source", "s", "reason", "r", "content",
            Map.of("aboutBody", "x", "project", Map.of("title", "x"))), "content");
        assertRefused(Map.of("source", "s", "reason", "r", "projectId", project, "content",
            Map.of("aboutBody", "x")), "projectId");
        assertRefused(change(project, "s", Map.of()), "content");
        assertRefused(change(project, "s", Map.of("title", "Shape", "tags", List.of("Java"))), "content");
        assertRefused(Map.of("source", " ", "reason", "r", "content", Map.of("aboutBody", "x")), "source");

        assertThat(http.withKey(HttpMethod.POST, "/api/v1/proposals",
            change(UUID.randomUUID(), "s", Map.of("title", "x"))).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    void anInvalidEditIsRefusedAtApproval_andTheProposalStaysPending() {
        UUID project = createProject("Bad edit", true);
        UUID id = submit(change(project, "bad-edit", Map.of("title", "Fine")));
        String path = INBOX + "/" + id + "/approve";

        assertThat(http.asAdmin(HttpMethod.POST, path,
            Map.of("publish", true, "content", Map.of("project", Map.of("title", "")))).getStatusCode())
            .isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(http.asAdmin(HttpMethod.POST, path,
            Map.of("publish", true, "content", Map.of("aboutBody", "wrong target"))).getStatusCode())
            .isEqualTo(HttpStatus.BAD_REQUEST);
        // The tag rule (#148) is the service's own, so this shows approval goes through it.
        assertThat(http.asAdmin(HttpMethod.POST, path,
            Map.of("publish", true, "content", Map.of("project", Map.of("tags", List.of())))).getStatusCode())
            .isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(http.asAdmin(HttpMethod.POST, path, Map.of()).getStatusCode())
            .as("publish left out").isEqualTo(HttpStatus.BAD_REQUEST);

        assertThat(status(id)).isEqualTo("PENDING");
        assertThat(project(project)).containsEntry("title", "Bad edit");
    }

    // ---- The list, and deletion ----

    @Test
    void theListFiltersByStatus_newestFirst() {
        UUID project = createProject("Listed", true);
        UUID first = submit(change(project, "list-a", Map.of("title", "A")));
        UUID second = submit(change(project, "list-b", Map.of("title", "B")));

        List<String> pending = ids(http.asAdmin(HttpMethod.GET, INBOX + "?status=PENDING&size=100", null).getBody());
        assertThat(pending).containsSubsequence(second.toString(), first.toString());

        http.asAdmin(HttpMethod.POST, INBOX + "/" + first + "/reject", null);
        assertThat(ids(http.asAdmin(HttpMethod.GET, INBOX + "?status=PENDING&size=100", null).getBody()))
            .contains(second.toString()).doesNotContain(first.toString());
        assertThat(ids(http.asAdmin(HttpMethod.GET, INBOX + "?size=100", null).getBody()))
            .contains(first.toString(), second.toString());
        assertThat(http.asAdmin(HttpMethod.GET, INBOX + "?status=nope", null).getStatusCode())
            .isEqualTo(HttpStatus.BAD_REQUEST);
    }

    @Test
    void deletingAProjectDeletesItsProposals() {
        UUID project = createProject("Deleted", true);
        UUID id = submit(change(project, "deleted", Map.of("title", "Never")));

        assertThat(http.asAdmin(HttpMethod.DELETE, "/api/v1/projects/" + project, null).getStatusCode())
            .isEqualTo(HttpStatus.NO_CONTENT);
        assertThat(http.asAdmin(HttpMethod.GET, INBOX + "/" + id, null).getStatusCode())
            .isEqualTo(HttpStatus.NOT_FOUND);
    }

    // ---- Helpers ----

    private UUID createProject(String title, boolean published) {
        return UUID.fromString((String) http.asAdmin(HttpMethod.POST, "/api/v1/projects", Map.of(
            "title", title, "description", "Description", "tags", List.of("Java"), "published", published,
            "links", List.of(Map.of("label", "Repo", "url", "https://example.com/r")))).getBody().get("id"));
    }

    private static Map<String, Object> change(UUID projectId, String source, Map<String, Object> fields) {
        Map<String, Object> body = new HashMap<>(newProject(source, fields));
        body.put("projectId", projectId);
        return body;
    }

    private static Map<String, Object> newProject(String source, Map<String, Object> fields) {
        return Map.of("source", source, "reason", "Because", "content", Map.of("project", fields));
    }

    private static Map<String, Object> newRepository(String source, String repoFullName, String title) {
        return newProject(source, Map.of(
            "title", title, "description", "d", "tags", List.of(), "repoFullName", repoFullName));
    }

    private static Map<String, Object> about(String source, String body) {
        return Map.of("source", source, "reason", "Because", "content", Map.of("aboutBody", body));
    }

    private UUID submit(Map<String, Object> body) {
        ResponseEntity<Map<String, Object>> response = http.withKey(HttpMethod.POST, "/api/v1/proposals", body);
        assertThat(response.getStatusCode()).as(String.valueOf(response.getBody())).isEqualTo(HttpStatus.CREATED);
        return UUID.fromString((String) response.getBody().get("id"));
    }

    private ResponseEntity<Map<String, Object>> approve(UUID id, boolean publish) {
        return http.asAdmin(HttpMethod.POST, INBOX + "/" + id + "/approve", Map.of("publish", publish));
    }

    private void assertRefused(Map<String, Object> body, String field) {
        ResponseEntity<Map<String, Object>> response = http.withKey(HttpMethod.POST, "/api/v1/proposals", body);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat((List<?>) response.getBody().get("errors")).extracting(e -> ((Map<?, ?>) e).get("field"))
            .asString().contains(field);
    }

    private String status(UUID id) {
        return jdbc.sql("SELECT status FROM content_proposal WHERE id = ?").param(id).query(String.class).single();
    }

    private Map<String, Object> project(UUID id) {
        return http.asAdmin(HttpMethod.GET, "/api/v1/admin/projects/" + id, null).getBody();
    }

    private String aboutBody() {
        return (String) http.asAdmin(HttpMethod.GET, "/api/v1/about", null).getBody().get("body");
    }

    private static List<String> tagNames(Map<String, Object> project) {
        return ((List<?>) project.get("tags")).stream().map(t -> (String) ((Map<?, ?>) t).get("name")).toList();
    }

    private static List<String> ids(Map<String, Object> page) {
        return ((List<?>) page.get("content")).stream().map(p -> (String) ((Map<?, ?>) p).get("id")).toList();
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> map(Map<String, Object> parent, String key) {
        return (Map<String, Object>) parent.get(key);
    }
}
