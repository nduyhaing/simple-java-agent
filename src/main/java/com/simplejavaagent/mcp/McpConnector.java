package com.simplejavaagent.mcp;

import java.net.URI;
import java.time.Duration;
import java.util.List;

import io.modelcontextprotocol.client.McpClient;
import io.modelcontextprotocol.client.McpSyncClient;
import io.modelcontextprotocol.client.transport.HttpClientSseClientTransport;
import io.modelcontextprotocol.client.transport.HttpClientStreamableHttpTransport;
import io.modelcontextprotocol.client.transport.customizer.McpSyncHttpClientRequestCustomizer;
import io.modelcontextprotocol.spec.McpClientTransport;
import org.springframework.ai.mcp.SyncMcpToolCallbackProvider;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.stereotype.Component;

/** Opens connections to MCP servers. */
@Component
public class McpConnector {

    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(5);
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(60);

    /** An open connection. Its tools work until it is closed. */
    public record Connection(McpSyncClient client, List<ToolCallback> tools) implements AutoCloseable {

        @Override
        public void close() {
            client.close();
        }
    }

    public Connection open(McpServer server) {
        McpSyncClient client = McpClient.sync(transport(server))
                .initializationTimeout(CONNECT_TIMEOUT.multipliedBy(2))
                .requestTimeout(REQUEST_TIMEOUT)
                .build();
        try {
            client.initialize();
            return new Connection(client, SyncMcpToolCallbackProvider.syncToolCallbacks(List.of(client)));
        } catch (RuntimeException e) {
            client.close();
            throw e;
        }
    }

    private static McpClientTransport transport(McpServer server) {
        URI url = URI.create(server.url());
        String site = url.getScheme() + "://" + url.getRawAuthority();
        McpSyncHttpClientRequestCustomizer signIn = (request, method, uri, body, context) -> {
            if (server.token() != null && server.header() != null) {
                request.setHeader(server.header(), server.token());
            } else if (server.token() != null) {
                request.setHeader("Authorization", "Bearer " + server.token());
            }
        };
        return switch (server.transport()) {
            case STREAMABLE_HTTP -> HttpClientStreamableHttpTransport.builder(site).endpoint(endpoint(url, "/mcp"))
                    .connectTimeout(CONNECT_TIMEOUT).httpRequestCustomizer(signIn).build();
            case SSE -> HttpClientSseClientTransport.builder(site).sseEndpoint(endpoint(url, "/sse"))
                    .connectTimeout(CONNECT_TIMEOUT).httpRequestCustomizer(signIn).build();
        };
    }

    private static String endpoint(URI url, String usual) {
        String path = url.getRawPath().isEmpty() ? usual : url.getRawPath();
        return url.getRawQuery() == null ? path : path + "?" + url.getRawQuery();
    }
}
