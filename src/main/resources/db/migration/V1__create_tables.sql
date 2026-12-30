CREATE TABLE account (
    id                uuid PRIMARY KEY,
    name              text NOT NULL,
    password_hash     text NOT NULL,
    role              text NOT NULL CHECK (role IN ('ADMIN', 'USER')),
    daily_token_limit bigint CHECK (daily_token_limit > 0),
    created_at        timestamptz NOT NULL DEFAULT now()
);
CREATE UNIQUE INDEX account_name ON account (lower(name));

CREATE TABLE provider (
    id       uuid PRIMARY KEY,
    name     text NOT NULL,
    kind     text NOT NULL CHECK (kind IN ('OLLAMA', 'OPENAI', 'AZURE_OPENAI')),
    base_url text NOT NULL,
    api_key  text -- Encrypted.
);
CREATE UNIQUE INDEX provider_name ON provider (lower(name));

CREATE TABLE mcp_server (
    id    uuid PRIMARY KEY,
    name  text NOT NULL,
    url   text NOT NULL,
    token text -- Encrypted.
);
CREATE UNIQUE INDEX mcp_server_name ON mcp_server (lower(name));

CREATE TABLE agent (
    id           uuid PRIMARY KEY,
    name         text NOT NULL,
    description  text NOT NULL DEFAULT '',
    instructions text NOT NULL,
    active       boolean NOT NULL DEFAULT true,
    provider_id  uuid REFERENCES provider, -- Null for the default provider.
    model        text,
    temperature  double precision,
    max_tokens   integer CHECK (max_tokens > 0),
    tools        text[] NOT NULL DEFAULT '{}',
    created_at   timestamptz NOT NULL DEFAULT now()
);
CREATE UNIQUE INDEX agent_name ON agent (lower(name));

CREATE TABLE agent_mcp_server (
    agent_id      uuid NOT NULL REFERENCES agent ON DELETE CASCADE,
    mcp_server_id uuid NOT NULL REFERENCES mcp_server ON DELETE CASCADE,
    PRIMARY KEY (agent_id, mcp_server_id)
);

-- The passages themselves are in the vector table that Spring AI creates.
CREATE TABLE document (
    id         uuid PRIMARY KEY,
    agent_id   uuid NOT NULL REFERENCES agent ON DELETE CASCADE,
    name       text NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX ON document (agent_id);

CREATE TABLE conversation (
    id         uuid PRIMARY KEY,
    account_id uuid NOT NULL REFERENCES account ON DELETE CASCADE,
    agent_id   uuid REFERENCES agent ON DELETE SET NULL, -- People keep their chats when an agent goes.
    title      text NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX ON conversation (account_id, created_at);

CREATE TABLE message (
    id              bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    conversation_id uuid NOT NULL REFERENCES conversation ON DELETE CASCADE,
    role            text NOT NULL CHECK (role IN ('USER', 'ASSISTANT')),
    content         text NOT NULL,
    reaction        text CHECK (reaction IN ('LIKE', 'DISLIKE')),
    created_at      timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX ON message (conversation_id, id);

CREATE TABLE share (
    token           text PRIMARY KEY,
    conversation_id uuid NOT NULL REFERENCES conversation ON DELETE CASCADE,
    last_message_id bigint NOT NULL,
    expires_at      timestamptz NOT NULL
);
CREATE INDEX ON share (conversation_id);

CREATE TABLE token_usage (
    id                bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    account_id        uuid REFERENCES account ON DELETE SET NULL,
    agent_id          uuid REFERENCES agent ON DELETE SET NULL,
    model             text NOT NULL,
    prompt_tokens     bigint NOT NULL,
    completion_tokens bigint NOT NULL,
    created_at        timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX ON token_usage (created_at);
CREATE INDEX ON token_usage (account_id, created_at);

INSERT INTO agent (id, name, description, instructions, tools) VALUES (
    gen_random_uuid(),
    'Assistant',
    'Answers everyday questions',
    'You are a helpful assistant. Answer briefly and clearly, in the language of the question. Use your tools for the current time, calculations and the weather instead of guessing.',
    '{current_time,calculate,weather}'
);
