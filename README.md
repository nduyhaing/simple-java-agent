# Simple Java Agent

An AI agent platform in Java that you run yourself, inspired by
[ntg-jvm-agent](https://github.com/nashtech-garage/ntg-jvm-agent). It works offline with a local model in Ollama,
or with OpenAI, Azure OpenAI and compatible services.

## Features

- **Agents** with their own instructions, model, temperature, tools and documents.
- **Models** from Ollama, OpenAI, Azure OpenAI or any service with the OpenAI API, chosen per agent.
- **Tools**: time, calculator, weather and any MCP server.
- **Knowledge** from PDF, Office, HTML and text files, found by meaning.
- **Chat** with streamed answers, history, reactions and share links that expire.
- **Accounts** with an administrator and a user role, private chats and daily token limits.
- **Administration** of agents, models, MCP servers, accounts and token usage.

## Getting started

You need Docker, for example [Rancher Desktop](https://rancherdesktop.io), and for local models
[Ollama](https://ollama.com). Java is not needed; the app is built in a container.

```powershell
ollama pull qwen3.5:2b
ollama pull qwen3-embedding:0.6b
.\start.ps1
```

Then open <http://localhost:5090> and create the administrator account. There is no default password.

If Windows blocks the script, run `powershell -ExecutionPolicy Bypass -File .\start.ps1`.
`docker compose down` stops the app and keeps your data; adding `--volumes` deletes the data too.

### Other model providers

Set `LLM_PROVIDER` in `.env` to `openai` or `azure`, fill in the settings below it, and run `start.ps1` again.
This provider also reads your documents. Each one keeps its own index, so add the documents again after switching.

Administrators can add more providers under **Admin > Models** and pick one per agent.

## Architecture

```mermaid
flowchart LR
    browser["Browser<br/>HTML and JavaScript"] -->|HTTP, server-sent events| app["Spring Boot app"]
    app --> db[("PostgreSQL<br/>+ pgvector")]
    app --> models["Ollama, OpenAI<br/>or Azure OpenAI"]
    app --> tools["MCP servers,<br/>weather"]
```

Java 25, Spring Boot 4, Spring AI 2, Spring Security, Flyway and PostgreSQL with pgvector.
The web page is plain HTML, CSS and JavaScript with no build step.

| Package in `com.simplejavaagent` | Contents |
| --- | --- |
| `account` | Sign-in, roles, accounts and encryption of stored keys |
| `agent` | Agents and their settings |
| `chat` | Running an agent, conversations, reactions and share links |
| `knowledge` | Reading, splitting and searching documents |
| `mcp` | MCP servers |
| `model` | Model providers |
| `tools` | Built-in tools |
| `usage` | Token usage |

To add a tool, write a `@Tool` method in a component and list it in the constructor of `tools/ToolRegistry.java`.

## Development

Run the tests in a container:

```powershell
docker build --target test .
```

To run the app outside a container you need JDK 25 and Maven. Start the database with `docker compose up -d db`, set
`DB_PASSWORD` and `APP_SECRET` to the values in `.env`, and run `mvn spring-boot:run`.

## Good to know

- The app serves plain HTTP to this computer only. Put it behind HTTPS, and limit sign-in attempts there, before
  opening it to a network.
- API keys and tokens are stored encrypted with `APP_SECRET` and never sent back to the browser.
- The weather tool sends the city name to [Open-Meteo](https://open-meteo.com), which is free for non-commercial use.
- For an MCP server on this computer, use `http://host.docker.internal:<port>/mcp`. Connect only servers you trust.
- Administrators see token counts, but the app gives them no way to open other people's chats.
- Small local models sometimes make mistakes or skip a tool. A larger `OLLAMA_CHAT_MODEL` does better but is slower.
