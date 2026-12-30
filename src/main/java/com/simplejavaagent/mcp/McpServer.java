package com.simplejavaagent.mcp;

import java.util.UUID;

/**
 * A Model Context Protocol server whose tools agents can use, reached over Streamable HTTP.
 *
 * @param token sent as a bearer token when set
 */
public record McpServer(UUID id, String name, String url, String token) {

    @Override
    public String toString() {
        return "McpServer[" + name + ", " + url + "]"; // Keeps the token out of logs.
    }
}
