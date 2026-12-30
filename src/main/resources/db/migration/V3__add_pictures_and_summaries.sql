CREATE TABLE picture (
    id         uuid PRIMARY KEY,
    message_id bigint NOT NULL REFERENCES message ON DELETE CASCADE,
    position   integer NOT NULL,
    type       text NOT NULL,
    data       bytea NOT NULL
);
CREATE INDEX ON picture (message_id, position);

-- The summary covers all messages up to and including summary_until.
ALTER TABLE conversation
    ADD summary text NOT NULL DEFAULT '',
    ADD summary_until bigint NOT NULL DEFAULT 0;

ALTER TABLE token_usage
    ADD purpose text NOT NULL DEFAULT 'ANSWER' CHECK (purpose IN ('ANSWER', 'TITLE', 'SUMMARY'));
