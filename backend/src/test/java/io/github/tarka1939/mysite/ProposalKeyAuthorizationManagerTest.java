package io.github.tarka1939.mysite;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.web.access.intercept.RequestAuthorizationContext;

/** The submit-only key (#356): when it is valid, and which settings refuse to start. */
class ProposalKeyAuthorizationManagerTest {

    private static final String KEY = "0123456789abcdef0123456789abcdef";

    @Test
    void theConfiguredKeyIsAdmitted() {
        assertThat(admits(new ProposalKeyAuthorizationManager("true", KEY), KEY)).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "0", "0123456789abcdef0123456789abcdeF", KEY + "0", "0123456789abcdef0123456789abcde"})
    void anyOtherKeyIsRefused(String presented) {
        assertThat(admits(new ProposalKeyAuthorizationManager("true", KEY), presented)).isFalse();
    }

    @Test
    void noHeaderIsRefused() {
        assertThat(admits(new ProposalKeyAuthorizationManager("true", KEY), null)).isFalse();
    }

    /** Off refuses even the configured key, and an empty key must not match an empty setting. */
    @Test
    void whileOff_nothingIsAdmitted() {
        assertThat(admits(new ProposalKeyAuthorizationManager("false", KEY), KEY)).isFalse();
        assertThat(admits(new ProposalKeyAuthorizationManager("false", ""), "")).isFalse();
        assertThat(admits(new ProposalKeyAuthorizationManager("yes", KEY), KEY)).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "short", "0123456789abcdef0123456789abcde"})
    void onWithAMissingOrShortKey_failsStartup(String key) {
        assertThatThrownBy(() -> new ProposalKeyAuthorizationManager("TRUE", key))
            .isInstanceOf(IllegalStateException.class)
            .hasMessageContaining("PROPOSALS_SUBMISSION_KEY");
    }

    @ParameterizedTest
    @ValueSource(strings = {KEY + " ", KEY + "\n", KEY + "\u00e9"})
    void onWithAKeyNoHeaderCanCarry_failsStartup_withoutQuotingIt(String key) {
        assertThatThrownBy(() -> new ProposalKeyAuthorizationManager("true", key))
            .isInstanceOf(IllegalStateException.class)
            .hasMessageContaining("PROPOSALS_SUBMISSION_KEY")
            .hasMessageNotContaining(KEY);
    }

    private static boolean admits(ProposalKeyAuthorizationManager manager, String presented) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        if (presented != null) {
            request.addHeader(ProposalKeyAuthorizationManager.KEY_HEADER, presented);
        }
        return manager.authorize(() -> null, new RequestAuthorizationContext(request)).isGranted();
    }
}
