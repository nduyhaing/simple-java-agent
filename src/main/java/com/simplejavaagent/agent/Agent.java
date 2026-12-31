package com.simplejavaagent.agent;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * An assistant with its own instructions, model and tools.
 *
 * @param active      whether people can chat with it
 * @param providerId  the service that runs its model, or null for the default one
 * @param model       the model, or null for the default one
 * @param temperature null for the model's own default
 * @param topP        share of the likeliest words the model chooses from, or null for the model's own default
 * @param maxTokens   longest answer, or null for the model's own default
 * @param tools       names of the built-in tools it may call
 * @param avatar      version of its picture, or null without one; only {@link AgentRepository#saveAvatar} changes it
 */
public record Agent(UUID id, String name, String description, String instructions, boolean active, UUID providerId,
        String model, Double temperature, Double topP, Integer maxTokens, List<String> tools, List<McpChoice> mcpServers,
        UUID avatar) {

    /**
     * An MCP server whose tools the agent may call.
     *
     * @param tools names of the tools, or null for all of them, also ones the server gets later
     */
    public record McpChoice(@NotNull UUID serverId, @Size(min = 1, max = 500) List<@Pattern(regexp = "[^,]+") String> tools) {

        public boolean allows(String tool) {
            return tools == null || tools.contains(tool);
        }
    }

    public Optional<McpChoice> mcpServer(UUID serverId) {
        return mcpServers.stream().filter(choice -> choice.serverId().equals(serverId)).findFirst();
    }
}
