ALTER TABLE account
    ADD email  text,
    ADD active boolean NOT NULL DEFAULT true;

ALTER TABLE mcp_server
    ADD transport text NOT NULL DEFAULT 'STREAMABLE_HTTP' CHECK (transport IN ('STREAMABLE_HTTP', 'SSE')),
    ADD header    text; -- Carries the token; null for a bearer token.

ALTER TABLE agent_mcp_server
    ADD tools text[]; -- Null for all tools, also ones the server gets later.
