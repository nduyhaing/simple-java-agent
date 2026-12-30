package com.simplejavaagent.mcp;

import java.util.UUID;

/**
 * A Model Context Protocol server whose tools agents can use.
 *
 * @param token  an API key or access token, or null
 * @param header carries the token as it is; null for the usual bearer token
 */
public record McpServer(UUID id, String name, Transport transport, String url, String header, String token) {

    /** SSE is the older way, which some servers still need. */
    public enum Transport { STREAMABLE_HTTP, SSE }

    @Override
    public String toString() {
        return "McpServer[" + name + ", " + url + "]"; // Keeps the token out of logs.
    }
}
