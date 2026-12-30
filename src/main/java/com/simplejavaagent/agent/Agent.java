package com.simplejavaagent.agent;

import java.util.List;
import java.util.UUID;

/**
 * An assistant with its own instructions, model and tools.
 *
 * @param active      whether people can chat with it
 * @param providerId  the service that runs its model, or null for the default one
 * @param model       the model, or null for the default one
 * @param temperature null for the model's own default
 * @param maxTokens   longest answer, or null for the model's own default
 * @param tools       names of the built-in tools it may call
 * @param mcpServers  ids of the MCP servers whose tools it may call
 */
public record Agent(UUID id, String name, String description, String instructions, boolean active, UUID providerId,
        String model, Double temperature, Integer maxTokens, List<String> tools, List<UUID> mcpServers) {
}
