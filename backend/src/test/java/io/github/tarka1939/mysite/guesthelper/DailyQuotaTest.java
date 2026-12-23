package io.github.tarka1939.mysite.guesthelper;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;

import org.junit.jupiter.api.Test;

class DailyQuotaTest {

    private Instant now = Instant.parse("2026-12-23T23:59:00Z");

    private final DailyQuota quota = new DailyQuota(2, new Clock() {
        @Override
        public ZoneId getZone() {
            return ZoneId.of("Europe/Warsaw");
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return Clock.fixed(now, zone);
        }

        @Override
        public Instant instant() {
            return now;
        }
    });

    @Test
    void runsOut_andComesBackAtMidnightUtc() {
        assertThat(quota.tryTake()).isTrue();
        assertThat(quota.hasLeft()).as("asking takes nothing").isTrue();
        assertThat(quota.tryTake()).isTrue();
        assertThat(quota.tryTake()).isFalse();
        assertThat(quota.hasLeft()).isFalse();

        now = Instant.parse("2026-12-24T00:00:00Z");
        assertThat(quota.hasLeft()).isTrue();
        assertThat(quota.tryTake()).isTrue();
    }
}
