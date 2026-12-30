package com.simplejavaagent.mcp;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;

import com.simplejavaagent.mcp.McpConnector.Connection;
import com.simplejavaagent.mcp.McpServer.Transport;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Talks to a tiny MCP server that wants the key "secret". */
class McpConnectorTest {

    private final McpConnector connector = new McpConnector();
    private final JsonMapper json = new JsonMapper();
    private final CountDownLatch end = new CountDownLatch(1);
    private HttpServer http;
    private volatile OutputStream events;

    @BeforeEach
    void start() throws IOException {
        http = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        http.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
        http.createContext("/mcp", exchange -> {
            if (!allowed(exchange, "Authorization", "Bearer secret")) {
                return;
            }
            String answer = exchange.getRequestMethod().equals("POST") ? answer(exchange) : null;
            if (answer != null) {
                exchange.getResponseHeaders().add("Content-Type", "application/json");
                byte[] body = answer.getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(200, body.length);
                exchange.getResponseBody().write(body);
            } else {
                exchange.sendResponseHeaders(exchange.getRequestMethod().equals("POST") ? 202 : 405, -1);
            }
            exchange.close();
        });
        http.createContext("/sse", exchange -> {
            if (!allowed(exchange, "X-API-Key", "secret")) {
                return;
            }
            exchange.getResponseHeaders().add("Content-Type", "text/event-stream");
            exchange.sendResponseHeaders(200, 0);
            events = exchange.getResponseBody();
            send("endpoint", "/messages");
            try {
                end.await();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });
        http.createContext("/messages", exchange -> {
            if (!allowed(exchange, "X-API-Key", "secret")) {
                return;
            }
            String answer = answer(exchange);
            exchange.sendResponseHeaders(202, -1);
            exchange.close();
            if (answer != null) {
                send("message", answer);
            }
        });
        http.start();
    }

    @AfterEach
    void stop() {
        end.countDown();
        http.stop(0);
    }

    @Test
    void usesStreamableHttpWithABearerToken() {
        callsTheTool(server(Transport.STREAMABLE_HTTP, "", null, "secret"));
    }

    @Test
    void usesSseWithAnApiKey() {
        callsTheTool(server(Transport.SSE, "/sse", "X-API-Key", "secret"));
    }

    @Test
    void failsWithTheWrongKey() {
        assertThatThrownBy(() -> connector.open(server(Transport.STREAMABLE_HTTP, "/mcp", null, "wrong")))
                .isInstanceOf(RuntimeException.class);
    }

    private void callsTheTool(McpServer server) {
        try (Connection connection = connector.open(server)) {
            assertThat(connection.tools()).singleElement().satisfies(tool -> {
                assertThat(tool.getToolDefinition().name()).isEqualTo("door_code");
                assertThat(tool.call("{}")).contains("4711");
            });
        }
    }

    private McpServer server(Transport transport, String path, String header, String token) {
        return new McpServer(UUID.randomUUID(), "Office", transport,
                "http://localhost:" + http.getAddress().getPort() + path, header, token);
    }

    private static boolean allowed(HttpExchange exchange, String header, String value) throws IOException {
        if (value.equals(exchange.getRequestHeaders().getFirst(header))) {
            return true;
        }
        exchange.sendResponseHeaders(401, -1);
        exchange.close();
        return false;
    }

    /** Returns null for notifications, which get no answer. */
    private String answer(HttpExchange exchange) throws IOException {
        JsonNode request = json.readTree(exchange.getRequestBody().readAllBytes());
        if (!request.has("id")) {
            return null;
        }
        String result = switch (request.path("method").asString()) {
            case "initialize" -> """
                    {"protocolVersion": %s, "capabilities": {"tools": {}}, "serverInfo": {"name": "Office", "version": "1"}}
                    """.formatted(request.path("params").path("protocolVersion"));
            case "tools/list" -> """
                    {"tools": [{"name": "door_code", "description": "Code of the door", "inputSchema": {"type": "object"}}]}""";
            case "tools/call" -> """
                    {"content": [{"type": "text", "text": "4711"}], "isError": false}""";
            default -> "{}";
        };
        return json.writeValueAsString(
                Map.of("jsonrpc", "2.0", "id", request.get("id"), "result", json.readTree(result)));
    }

    private synchronized void send(String event, String data) throws IOException {
        events.write(("event: " + event + "\ndata: " + data + "\n\n").getBytes(StandardCharsets.UTF_8));
        events.flush();
    }
}
