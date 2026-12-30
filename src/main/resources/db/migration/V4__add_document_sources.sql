ALTER TABLE document
    ADD source  text NOT NULL DEFAULT 'FILE' CHECK (source IN ('FILE', 'WEB_PAGE', 'TEXT')),
    ADD address text, -- Of a web page.
    ADD content bytea, -- What a file or text holds, until it has been read.
    ADD active  boolean NOT NULL DEFAULT true,
    ADD status  text NOT NULL DEFAULT 'READY' CHECK (status IN ('WAITING', 'READY', 'FAILED')),
    ADD error   text;
CREATE INDEX ON document (created_at) WHERE status = 'WAITING';
