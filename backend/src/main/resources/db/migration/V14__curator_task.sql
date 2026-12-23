-- Issue #360, Phase 7f: which projects the curator still has to look at, and when it last did. The
-- design is docs/DECISIONS.md's 2026-12-23 ADR, and the columns are described in docs/DATA_MODEL.md.
--
-- Additive: the previous jar, which a rollback restarts, never names this table.

CREATE TABLE curator_task (
    -- One row per project, so a second change before the run moves the run instead of adding one.
    project_id  uuid         PRIMARY KEY REFERENCES project (id) ON DELETE CASCADE,
    -- When to run next. Null when there is nothing to do.
    due_at      timestamptz,
    last_run_at timestamptz,
    -- Runs since the last change, so one that keeps failing is given up on.
    attempts    integer      NOT NULL DEFAULT 0
);

-- What the scheduled job looks for.
CREATE INDEX ix_curator_task_due_at ON curator_task (due_at) WHERE due_at IS NOT NULL;
