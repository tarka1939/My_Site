-- Issue #356, Phase 7e: the review inbox. A row is a suggested change to one project or to the
-- About page, waiting for the admin or already decided. Nothing here is ever public. The design is
-- docs/DECISIONS.md's 2026-12-22 ADR, and the columns are described in docs/DATA_MODEL.md.
--
-- Additive: the previous jar, which a rollback restarts, never names this table.

CREATE TABLE content_proposal (
    id          uuid         PRIMARY KEY,
    target      varchar(20)  NOT NULL,
    -- CASCADE: a proposal to change a project that no longer exists can never be applied. Null for
    -- the About page, and for a new project until approving it creates one.
    project_id  uuid         REFERENCES project (id) ON DELETE CASCADE,
    status      varchar(20)  NOT NULL,
    source      varchar(50)  NOT NULL,
    reason      varchar(500) NOT NULL,
    proposed    jsonb        NOT NULL,
    -- The target's curated content when the proposal was made. Null for a new project.
    base        jsonb,
    created_at  timestamptz  NOT NULL DEFAULT now(),
    decided_at  timestamptz,

    CONSTRAINT ck_content_proposal_target CHECK (target IN ('PROJECT', 'ABOUT')),
    CONSTRAINT ck_content_proposal_status
        CHECK (status IN ('PENDING', 'APPROVED', 'REJECTED', 'SUPERSEDED')),
    CONSTRAINT ck_content_proposal_about_has_no_project
        CHECK (target = 'PROJECT' OR project_id IS NULL),
    CONSTRAINT ck_content_proposal_decided_at
        CHECK ((status = 'PENDING') = (decided_at IS NULL))
);

-- The inbox: one status, newest first. Also what superseding looks pending rows up by.
CREATE INDEX ix_content_proposal_status_created_at ON content_proposal (status, created_at DESC);

-- The same list with no status filter.
CREATE INDEX ix_content_proposal_created_at ON content_proposal (created_at DESC);

-- What the CASCADE above looks rows up by. Postgres does not index a foreign key by itself.
CREATE INDEX ix_content_proposal_project_id ON content_proposal (project_id);
