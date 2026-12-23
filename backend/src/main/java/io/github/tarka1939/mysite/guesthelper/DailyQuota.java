package io.github.tarka1939.mysite.guesthelper;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;

/**
 * How many questions are left today (UTC), for the whole site. In memory, so a restart gives the day
 * back; the spend limit on the API key is what holds if that ever mattered.
 *
 * <p>Not a second key in {@code InMemoryRateLimiter}: that keeps every caller's keys, which come from
 * visitors' addresses, for as long as the longest window anyone asks for. A day's window here would
 * keep them for a day instead of an hour.
 */
class DailyQuota {

    private final int limit;
    private final Clock clock;
    private LocalDate day = LocalDate.EPOCH;
    private int used;

    DailyQuota(int limit, Clock clock) {
        this.limit = limit;
        this.clock = clock;
    }

    synchronized boolean tryTake() {
        if (!hasLeft()) {
            return false;
        }
        used++;
        return true;
    }

    synchronized boolean hasLeft() {
        LocalDate today = LocalDate.now(clock.withZone(ZoneOffset.UTC));
        if (!today.equals(day)) {
            day = today;
            used = 0;
        }
        return used < limit;
    }
}
