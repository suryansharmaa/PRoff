-- Additive baseline compatible with databases previously initialized by Hibernate.
CREATE TABLE IF NOT EXISTS review_entry (
    id uuid PRIMARY KEY,
    owner_id varchar(255) NOT NULL,
    created_at timestamp with time zone NOT NULL,
    language varchar(255),
    repository varchar(255),
    pull_number integer,
    job_key varchar(255) UNIQUE,
    state varchar(255),
    result text
);
CREATE INDEX IF NOT EXISTS review_owner_recent ON review_entry (owner_id, created_at DESC, id DESC);
CREATE INDEX IF NOT EXISTS review_pending ON review_entry (state, created_at)
    WHERE state IN ('QUEUED', 'RUNNING');

CREATE TABLE IF NOT EXISTS connection (
    repo_id bigint PRIMARY KEY,
    installation bigint NOT NULL,
    owner_id varchar(255) NOT NULL,
    full_name varchar(255) NOT NULL,
    enabled boolean NOT NULL,
    publish boolean NOT NULL
);
CREATE INDEX IF NOT EXISTS connection_owner ON connection (owner_id);
