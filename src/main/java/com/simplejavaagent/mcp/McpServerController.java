package com.simplejavaagent.mcp;

import java.util.List;
import java.util.UUID;

import com.simplejavaagent.mcp.McpConnector.Connection;
import com.simplejavaagent.mcp.McpServer.Transport;
import com.simplejavaagent.web.NotFoundException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/admin/mcp-servers")
class McpServerController {

    private static final Logger log = LoggerFactory.getLogger(McpServerController.class);

    /** What the browser gets: never the token, only whether there is one. */
    record McpServerView(UUID id, String name, Transport transport, String url, String header, boolean hasToken) {

        static McpServerView of(McpServer server) {
            return new McpServerView(server.id(), server.name(), server.transport(), server.url(), server.header(),
                    server.token() != null);
        }
    }

    /** @param token may be left out when changing a server at the same address, which keeps the current one */
    record McpServerRequest(
            @NotBlank @Size(max = 100) String name,
            @NotNull Transport transport,
            @NotNull @Size(max = 500) @Pattern(regexp = "https?://\\S+", message = "must be a web address") String url,
            @Size(max = 100) @Pattern(regexp = HEADER, message = "is not a header that can carry a token") String header,
            @Size(max = 4000) @Pattern(regexp = "[ -~]*", message = "has unusual characters") String token) {

        /** Leaves out headers that belong to the connection itself. */
        private static final String HEADER =
                "(?i)(?!(host|connection|content-length|content-type|accept|expect|upgrade)$)[a-z0-9_-]*";
    }

    record ToolView(String name, String description) {
    }

    private final McpServerRepository servers;
    private final McpConnector connector;

    McpServerController(McpServerRepository servers, McpConnector connector) {
        this.servers = servers;
        this.connector = connector;
    }

    @GetMapping
    List<McpServerView> list() {
        return servers.findAll().stream().map(McpServerView::of).toList();
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    McpServerView create(@Valid @RequestBody McpServerRequest request) {
        return save(UUID.randomUUID(), request, null);
    }

    @PutMapping("/{id}")
    McpServerView update(@PathVariable UUID id, @Valid @RequestBody McpServerRequest request) {
        McpServer current = require(id);
        // A stored token is only ever sent to the address it was entered for.
        return save(id, request, current.url().equals(request.url()) ? current.token() : null);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(@PathVariable UUID id) {
        if (!servers.delete(id)) {
            throw new NotFoundException("MCP server not found");
        }
    }

    /** Connects to the server and lists its tools, which also shows whether it works. */
    @GetMapping("/{id}/tools")
    List<ToolView> tools(@PathVariable UUID id) {
        McpServer server = require(id);
        try (Connection connection = connector.open(server)) {
            return connection.tools().stream()
                    .map(tool -> new ToolView(tool.getToolDefinition().name(), tool.getToolDefinition().description()))
                    .toList();
        } catch (RuntimeException e) {
            log.warn("Cannot connect to {}", server, e);
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Cannot connect to " + server.name(), e);
        }
    }

    private McpServer require(UUID id) {
        return servers.find(id).orElseThrow(() -> new NotFoundException("MCP server not found"));
    }

    private McpServerView save(UUID id, McpServerRequest request, String currentToken) {
        String token = request.token() == null || request.token().isBlank() ? currentToken : request.token().strip();
        McpServer server = new McpServer(id, request.name().strip(), request.transport(), request.url(),
                request.header() == null || request.header().isBlank() ? null : request.header(), token);
        servers.save(server);
        return McpServerView.of(server);
    }
}
