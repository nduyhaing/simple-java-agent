ALTER TABLE agent
    ADD top_p double precision CHECK (top_p BETWEEN 0 AND 1);

CREATE TABLE avatar (
    agent_id uuid PRIMARY KEY REFERENCES agent ON DELETE CASCADE,
    version  uuid NOT NULL, -- Changes with the picture, so that browsers can keep each one forever.
    type     text NOT NULL,
    data     bytea NOT NULL
);
