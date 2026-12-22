package io.github.tarka1939.mysite.proposal;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import io.github.tarka1939.mysite.TestPostgres;
import io.github.tarka1939.mysite.auth.AdminUserRepository;

/** The shipped defaults: no inbox. No property is set here, on purpose. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Testcontainers
@ActiveProfiles("test")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ProposalDisabledIntegrationTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = TestPostgres.container();

    @LocalServerPort
    private int port;

    @Autowired
    private AdminUserRepository admins;

    @Autowired
    private PasswordEncoder encoder;

    private ProposalTestSupport http;

    @BeforeAll
    void logIn() {
        http = new ProposalTestSupport(port, admins, encoder);
    }

    @Test
    void noKeyOpensTheSubmitEndpoint() {
        Map<String, Object> body = Map.of("source", "s", "reason", "r", "content", Map.of("aboutBody", "x"));

        assertThat(http.withKey(HttpMethod.POST, "/api/v1/proposals", body).getStatusCode())
            .isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(http.call(HttpMethod.POST, "/api/v1/proposals", ProposalTestSupport.keyHeaders(""), body)
            .getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    /** What the admin page reads as "the inbox is off". */
    @Test
    void theAdminList_is404() {
        assertThat(http.asAdmin(HttpMethod.GET, "/api/v1/admin/proposals", null).getStatusCode())
            .isEqualTo(HttpStatus.NOT_FOUND);
    }
}
