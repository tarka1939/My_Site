package io.github.tarka1939.mysite.curator;

import java.sql.Types;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** Every statement run against {@code curator_task}. Each is one statement, so none can race. */
@Component
@ConditionalOnCuratorEnabled
class CuratorTaskStore {

    /** A project the job has taken, and how many times it has been tried since its last change. */
    record Task(UUID projectId, int attempts) {
    }

    private final JdbcClient jdbc;

    CuratorTaskStore(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** Asks for a run at {@code at}, or {@code interval} after the last one if that is later. */
    void request(UUID projectId, Instant at, Duration interval) {
        // GREATEST ignores a null, which last_run_at is until the first run.
        jdbc.sql("""
                INSERT INTO curator_task (project_id, due_at) VALUES (:projectId, :at)
                ON CONFLICT (project_id) DO UPDATE
                   SET due_at = GREATEST(excluded.due_at, curator_task.last_run_at + make_interval(secs => :interval)),
                       attempts = 0
                """)
            .param("projectId", projectId)
            .param("at", utc(at), Types.TIMESTAMP_WITH_TIMEZONE)
            .param("interval", interval.toSeconds(), Types.DOUBLE)
            .update();
    }

    /**
     * Takes the task that has been due longest. Taken means no longer due, so if the process dies
     * during the run that run is lost until the next change, and never repeated.
     */
    Optional<Task> takeDue(Instant now) {
        return jdbc.sql("""
                UPDATE curator_task SET due_at = NULL, last_run_at = :now, attempts = attempts + 1
                 WHERE project_id = (
                       SELECT project_id FROM curator_task WHERE due_at <= :now
                        ORDER BY due_at LIMIT 1 FOR UPDATE SKIP LOCKED)
                RETURNING project_id, attempts
                """)
            .param("now", utc(now), Types.TIMESTAMP_WITH_TIMEZONE)
            .query((row, index) -> new Task(row.getObject("project_id", UUID.class), row.getInt("attempts")))
            .optional();
    }

    /** Asks for another try, unless a change during the failed one has asked for a run already. */
    void retry(UUID projectId, Instant at) {
        jdbc.sql("UPDATE curator_task SET due_at = :at WHERE project_id = :projectId AND due_at IS NULL")
            .param("at", utc(at), Types.TIMESTAMP_WITH_TIMEZONE)
            .param("projectId", projectId)
            .update();
    }

    private static OffsetDateTime utc(Instant instant) {
        return instant.atOffset(ZoneOffset.UTC);
    }
}
