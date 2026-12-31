# Simple Java Agent

[![CI](https://github.com/nduyhaing/simple-java-agent/actions/workflows/ci.yml/badge.svg)](https://github.com/nduyhaing/simple-java-agent/actions/workflows/ci.yml)

An AI agent platform in Java that you run yourself, inspired by
[ntg-jvm-agent](https://github.com/nashtech-garage/ntg-jvm-agent). It works offline with a local model in Ollama,
or with OpenAI, Azure OpenAI and compatible services.

## Features

- **Agents** with their own picture, instructions, model, temperature, tools and documents.
- **Models** from Ollama, OpenAI, Azure OpenAI or any service with the OpenAI API, chosen per agent.
- **Tools**: time, calculator, weather, web pages, Wikipedia, web search and any MCP server.
- **Knowledge** from PDF, Office, HTML and text files, web pages and typed text, found by meaning.
- **Chat** with streamed answers, pictures, history, reactions and share links that expire.
- **Long chats**: older messages are summed up, so the agent still remembers them. New chats get a title by themselves.
- **Accounts** with an administrator and a user role, private chats and daily token limits; they can be turned off.
- **Administration** of agents, models, MCP servers and accounts, with a chart of the tokens used in any period.
- **Monitoring** with Prometheus and Grafana, if you turn it on.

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

### Use from other computers

Normally only this computer can open the app. To let others use it over HTTPS:

1. Start the app and create the administrator account first. Until then, whoever opens the page can do it.
2. Add these lines to `.env`, with the name or IP address that people will type in the browser:

   ```
   COMPOSE_PROFILES=https
   HTTPS_HOST=192.168.1.20
   ```

   With daily [backups](#backups), use one line for both: `COMPOSE_PROFILES=backup,https`. The same goes for
   [monitoring](#monitoring).

3. Run `start.ps1` again. This starts [Caddy](https://caddyserver.com) in front of the app, on ports 80 and 443. Set
   `HTTP_PORT` and `HTTPS_PORT` if they are taken. The firewall of this computer must let both in.

A public name such as `agent.example.com` gets a certificate from Let's Encrypt, if the name leads to this computer and
the internet can reach ports 80 and 443. For IP addresses and names inside your network, Caddy makes its own
certificate. Browsers warn about it until each computer trusts its authority. Get the file for that with
`docker compose cp https:/data/caddy/pki/authorities/local/root.crt .` and add it to the trusted root certificates.

To stop, run `docker compose down`, remove these lines from `.env`, and run `start.ps1`.

### Backups

```powershell
.\backup.ps1
.\restore.ps1 -File .\backups\agent-2026-12-31-120000.dump
```

`backup.ps1` saves accounts, agents, chats and documents in one file in `backups`, or in another `-Folder`, while the
app keeps running. Run it before updates. Copy the files to another place, and keep them private: they contain all chats.

To save the database once a day, add `COMPOSE_PROFILES=backup` to `.env` and run `start.ps1`. The files are called
`auto-...dump`, and the latest 14 are kept; your own backups are never deleted. This works while Docker runs, and
catches up after the computer was off. `BACKUP_FOLDER` can name a folder on another disk, which also helps when this one
breaks. `docker compose logs backup` shows whether it works.

`restore.ps1` replaces everything with what is in the file. It asks first, saves the current state, and changes nothing
if the file is damaged. The app is not available for a moment. On a new computer, put your old `.env` in the folder
before you restore: without its `APP_SECRET`, API keys and tokens have to be entered again.

### Alerts

```powershell
.\alerts.ps1 -On
```

Windows then checks every 5 minutes, and shows a notification when

- the app has not answered for about 5 minutes, also because Docker is not running,
- the app reports errors, at most once an hour,
- the daily backup is turned on, but the last one is more than a day old.

It tells again after a day, and when the problem is over. This works while you are signed in to Windows. If you miss a
notification, open the notification center. `.\alerts.ps1` checks once, and `.\alerts.ps1 -Off` turns the alerts off;
do that before you stop the app for long or move its folder.

### Monitoring

Add `COMPOSE_PROFILES=monitoring` to `.env`, run `start.ps1` and open <http://localhost:5093>. Grafana then shows, for
the last 30 days, whether the app runs, how often models are asked, fail and how long they take, tokens, requests of
browsers, memory and database connections. Chats and names of people are not in there.
Counts are close estimates; **Admin > Usage** has the exact tokens.

The page needs no sign-in, but opens on this computer only, and nobody can change anything in it. The numbers come from
the app at `/actuator/prometheus` on port 8081, which only the other containers reach. Grafana and Prometheus are a
download of about 2.5 GB and need about 500 MB of memory. To change the page, edit `monitoring/app.json`.

To stop, run `docker compose down`, remove the line from `.env`, and run `start.ps1`.

### Other model providers

Set `LLM_PROVIDER` in `.env` to `openai` or `azure`, fill in the settings below it, and run `start.ps1` again.
This provider also reads your documents. Each one keeps its own index, so add the documents again after switching.

Administrators can add more providers under **Admin > Models** and pick one per agent.

### Knowledge

Under **Admin > Agents > Documents** you can add files, public web pages and your own text. They are read in the
background, one after the other; the list shows when each is ready or why it failed. There you can also:

- see, change, add and delete the passages a document was split into,
- turn a document off without deleting it,
- fetch a web page again after it changed, which replaces passages you changed by hand,
- try a search to see what the agent would find for a question.

### Web tools

The second service, in `mcp-server`, is an MCP server with tools for the web:

| Tool | Notes |
| --- | --- |
| `read_web_page` | Public pages only; refuses this computer and private networks |
| `search_wikipedia` | In any language |
| `web_search` | Appears once `BRAVE_SEARCH_API_KEY` is set in `.env`; uses [Brave Search](https://brave.com/search/api/) |

It is already listed under **Admin > MCP** as "Web tools". To use it, change an agent and tick it under **MCP servers**.
Web pages can try to mislead a model, so give these tools only to agents that need them.

### Other MCP servers

Add them under **Admin > MCP**. The app connects over Streamable HTTP or the older SSE, and signs in with a bearer
token or with an API key in a header that you name. After you tick a server for an agent, **MCP tools** next to that
agent lets you allow only some of its tools. If two servers have a tool with the same name, the agent gets only one.

## Architecture

```mermaid
flowchart LR
    browser["Browser<br/>HTML and JavaScript"] -->|HTTP, server-sent events| app["Spring Boot app"]
    app --> db[("PostgreSQL<br/>+ pgvector")]
    app --> models["Ollama, OpenAI<br/>or Azure OpenAI"]
    app --> web["Web tools<br/>(mcp-server)"]
    app --> tools["Other MCP servers,<br/>weather"]
    web --> internet["Web pages, Wikipedia,<br/>Brave Search"]
```

Java 25, Spring Boot 4, Spring AI 2, Spring Security, Flyway and PostgreSQL with pgvector.
The web page is plain HTML, CSS and JavaScript with no build step.

| Package in `com.simplejavaagent` | Contents |
| --- | --- |
| `account` | Sign-in, roles, accounts and encryption of stored keys |
| `agent` | Agents and their settings |
| `chat` | Running an agent, conversations, pictures, summaries, reactions and share links |
| `knowledge` | Reading documents and web pages in the background, passages and search |
| `mcp` | MCP servers |
| `model` | Model providers |
| `tools` | Built-in tools |
| `usage` | Token usage |

To add a built-in tool, write a `@Tool` method in a component and list it in the constructor of
`tools/ToolRegistry.java`. To add one to the MCP server, list it in `McpServerApplication.java`.

## Development

Run the tests in a container:

```powershell
docker build --target test .
docker build --target test mcp-server
```

The first command also starts a PostgreSQL inside the build, for the tests that need a database. They are skipped when
you run `mvn test` yourself, unless `TEST_DB_URL` names an empty database for them; they delete what is in it.

GitHub runs the same tests for every push to `main` and every pull request.

To run the app outside a container you need JDK 25 and Maven. Start the database with `docker compose up -d db`, set
`DB_PASSWORD` and `APP_SECRET` to the values in `.env`, and run `mvn spring-boot:run`. The MCP server starts the same way in its own folder,
on port 5092.

## Good to know

- The app itself serves plain HTTP to this computer only. Other computers need [HTTPS](#use-from-other-computers).
- After 5 wrong passwords in a row, nobody can sign in with that name for 15 minutes. People who are signed in stay
  signed in. An administrator can end the wait by setting a new password, and so does a restart of the app. To change
  the numbers, see `app.sign-in` in `application.yml`.
- API keys and tokens are stored encrypted with `APP_SECRET` and never sent back to the browser.
- The weather tool sends the city name to [Open-Meteo](https://open-meteo.com), which is free for non-commercial use.
- For an MCP server on this computer, use `http://host.docker.internal:<port>/mcp`. Connect only servers you trust.
- Administrators see token counts, but the app gives them no way to open other people's chats.
- Pictures need a model that can read them, such as `qwen3.5`. Without a graphics card, one can take half a minute
  or more. The web page shrinks large ones to 1024 pixels first, so very small print may get lost.
- Without a graphics card, reading documents takes about 3 seconds per passage, roughly half a page. Agents can use
  a new document once it is ready.
- Long Excel tables are split, and each passage repeats the names of the sheet and the columns. The names must be in the
  first full row; titles above them are fine.
- Files are not kept once they have been read, only their passages. PDF files that are just scanned pictures have no
  text to read.
- Daily token limits start again at midnight in the `TIME_ZONE` set in `.env`, for example `Europe/Zurich`; without it,
  in UTC. The usage chart shows days in the time zone of the browser.
- Titles and summaries use the agent's own model, and their tokens count towards the daily limit. When summaries
  start is set under `app.chat` in `application.yml`.
- Small local models sometimes make mistakes or skip a tool. A larger `OLLAMA_CHAT_MODEL` does better but is slower.

## License

[MIT](LICENSE)
