package com.simplejavaagent.mcp;

import java.net.URI;
import java.time.Duration;
import java.util.List;

import io.modelcontextprotocol.client.McpClient;
import io.modelcontextprotocol.client.McpSyncClient;
import io.modelcontextprotocol.client.transport.HttpClientStreamableHttpTransport;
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
        URI url = URI.create(server.url());
        String endpoint = url.getRawPath().isEmpty() ? "/mcp" : url.getRawPath();
        if (url.getRawQuery() != null) {
            endpoint += "?" + url.getRawQuery();
        }
        var transport = HttpClientStreamableHttpTransport.builder(url.getScheme() + "://" + url.getRawAuthority())
                .endpoint(endpoint)
                .connectTimeout(CONNECT_TIMEOUT);
        if (server.token() != null) {
            transport.httpRequestCustomizer((request, method, uri, body, context) ->
                    request.setHeader("Authorization", "Bearer " + server.token()));
        }
        McpSyncClient client = McpClient.sync(transport.build())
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
}
