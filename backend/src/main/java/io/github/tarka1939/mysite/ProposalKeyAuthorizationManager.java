package io.github.tarka1939.mysite;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.function.Supplier;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.authorization.AuthorizationManager;
import org.springframework.security.authorization.AuthorizationResult;
import org.springframework.security.core.Authentication;
import org.springframework.security.web.access.intercept.RequestAuthorizationContext;
import org.springframework.stereotype.Component;

/**
 * Admits a request that carries the submit-only proposal key (#356), and looks at nothing else: who
 * is logged in does not matter. {@code SecurityConfig} applies it to {@code POST /api/v1/proposals}
 * alone, which is what makes the key submit-only.
 *
 * <p>In the root package rather than in the {@code proposal} module, because {@code SecurityConfig}
 * needs it whether or not that module's beans exist. It therefore reads the flag itself, and while
 * the inbox is off it refuses every request, so the filter chain stays closed.
 *
 * <p>The key travels in its own header. In {@code Authorization} the resource server would take it
 * for a JWT and refuse it before this ran.
 */
@Component
public class ProposalKeyAuthorizationManager implements AuthorizationManager<RequestAuthorizationContext> {

    public static final String KEY_HEADER = "X-Proposal-Key";

    /** A guessability floor. {@code openssl rand -hex 32}, which the docs suggest, gives 64. */
    static final int MIN_KEY_LENGTH = 32;

    /** Null while the inbox is off, when no key is valid. */
    private final byte[] key;

    /**
     * @throws IllegalStateException if the inbox is on and the key is missing, short, or has a
     *     character that a header cannot carry unchanged. The message never quotes the key.
     */
    ProposalKeyAuthorizationManager(
        @Value("${app.proposals.enabled:false}") String enabled,
        @Value("${app.proposals.submission-key:}") String submissionKey
    ) {
        // The comparison ConditionalOnProposalsEnabled makes, so the two cannot disagree.
        if (!"true".equalsIgnoreCase(enabled)) {
            this.key = null;
            return;
        }
        if (submissionKey == null || submissionKey.length() < MIN_KEY_LENGTH) {
            throw new IllegalStateException(
                "app.proposals.enabled is true but app.proposals.submission-key "
                    + "(PROPOSALS_SUBMISSION_KEY) is missing or shorter than " + MIN_KEY_LENGTH
                    + " characters. Set one, for example from \"openssl rand -hex 32\", or set "
                    + "app.proposals.enabled=false to leave the inbox off.");
        }
        if (!submissionKey.chars().allMatch(c -> c > 0x20 && c < 0x7F)) {
            throw new IllegalStateException(
                "app.proposals.submission-key (PROPOSALS_SUBMISSION_KEY) must be printable ASCII "
                    + "with no spaces, or no request header could ever match it.");
        }
        this.key = submissionKey.getBytes(StandardCharsets.US_ASCII);
    }

    @Override
    public AuthorizationResult authorize(
        Supplier<? extends Authentication> authentication, RequestAuthorizationContext context
    ) {
        String presented = context.getRequest().getHeader(KEY_HEADER);
        // MessageDigest.isEqual, not equals: it does not stop at the first wrong byte, so its timing
        // does not say how much of a guess was right.
        return new AuthorizationDecision(key != null && presented != null
            && MessageDigest.isEqual(key, presented.getBytes(StandardCharsets.UTF_8)));
    }
}
