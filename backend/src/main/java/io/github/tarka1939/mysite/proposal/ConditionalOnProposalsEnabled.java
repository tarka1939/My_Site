package io.github.tarka1939.mysite.proposal;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;

/**
 * The Phase 7e feature flag, on 7a's pattern ({@code ConditionalOnGithubSyncEnabled}, whose javadoc
 * says why a named condition). Absent is off, and only {@code true}, in any case, is on.
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@Documented
@ConditionalOnProperty(prefix = "app.proposals", name = "enabled", havingValue = "true")
@interface ConditionalOnProposalsEnabled {
}
