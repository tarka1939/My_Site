package io.github.tarka1939.mysite.guesthelper;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;

/** The Phase 7g flag, on the pattern of {@code ConditionalOnGithubSyncEnabled}. Absent is off. */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@Documented
@ConditionalOnProperty(prefix = "app.guest-helper", name = "enabled", havingValue = "true")
public @interface ConditionalOnGuestHelperEnabled {
}
