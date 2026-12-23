package io.github.tarka1939.mysite.proposal;

import java.util.Map;

import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.client.DefaultResponseErrorHandler;
import org.springframework.web.client.RestTemplate;

import io.github.tarka1939.mysite.auth.AdminUser;
import io.github.tarka1939.mysite.auth.AdminUserRepository;

/** An HTTP client for one running server, and the admin login the proposal tests share. */
final class ProposalTestSupport {

    static final String KEY = "test-only-proposal-key-0123456789abcdef";

    private static final String PASSWORD = "s3cure-p@ssword!";

    private final String root;
    private final String adminToken;
    private final RestTemplate rest = new RestTemplate(new JdkClientHttpRequestFactory());

    ProposalTestSupport(int port, AdminUserRepository admins, PasswordEncoder encoder) {
        this.root = "http://localhost:" + port;
        rest.setErrorHandler(new DefaultResponseErrorHandler() {
            @Override
            public boolean hasError(ClientHttpResponse response) {
                return false;
            }
        });
        seedAdmin(admins, encoder);
        this.adminToken = (String) call(HttpMethod.POST, "/api/v1/auth/login", new HttpHeaders(),
            Map.of("username", "proposal-admin", "password", PASSWORD)).getBody().get("token");
    }

    ResponseEntity<Map<String, Object>> asAdmin(HttpMethod method, String path, Object body) {
        return call(method, path, adminHeaders(), body);
    }

    /** With the submit-only key. */
    ResponseEntity<Map<String, Object>> withKey(HttpMethod method, String path, Object body) {
        return call(method, path, keyHeaders(KEY), body);
    }

    HttpHeaders adminHeaders() {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(adminToken);
        return headers;
    }

    static HttpHeaders keyHeaders(String key) {
        HttpHeaders headers = new HttpHeaders();
        headers.set("X-Proposal-Key", key);
        return headers;
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    ResponseEntity<Map<String, Object>> call(HttpMethod method, String path, HttpHeaders headers, Object body) {
        return (ResponseEntity) rest.exchange(root + path, method, new HttpEntity<>(body, headers), Map.class);
    }

    /** The same reflection as the other integration tests: the AdminUser constructor is protected. */
    private static void seedAdmin(AdminUserRepository admins, PasswordEncoder encoder) {
        try {
            var constructor = AdminUser.class.getDeclaredConstructor();
            constructor.setAccessible(true);
            AdminUser admin = constructor.newInstance();
            var username = AdminUser.class.getDeclaredField("username");
            username.setAccessible(true);
            username.set(admin, "proposal-admin");
            var email = AdminUser.class.getDeclaredField("email");
            email.setAccessible(true);
            email.set(admin, "proposal-admin@example.invalid");
            admin.setPasswordHash(encoder.encode(PASSWORD));
            admins.saveAndFlush(admin);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }
}
