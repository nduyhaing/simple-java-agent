package com.simplejavaagent.agent;

import java.io.IOException;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.simplejavaagent.agent.Agent.McpChoice;
import com.simplejavaagent.knowledge.KnowledgeService;
import com.simplejavaagent.tools.ToolRegistry;
import com.simplejavaagent.web.NotFoundException;
import com.simplejavaagent.web.Picture;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api")
class AgentController {

    /** What people who chat see. The instructions are for administrators only. */
    record AgentSummary(UUID id, String name, String description, UUID avatar) {
    }

    record AgentRequest(
            @NotBlank @Size(max = 100) String name,
            @NotNull @Size(max = 500) String description,
            @NotBlank @Size(max = 20_000) String instructions,
            boolean active,
            UUID providerId,
            @Size(max = 200) String model,
            @DecimalMin("0") @DecimalMax("2") Double temperature,
            @DecimalMin("0") @DecimalMax("1") Double topP,
            @Positive Integer maxTokens,
            @NotNull List<@NotBlank String> tools,
            @NotNull List<@NotNull @Valid McpChoice> mcpServers) {

        Agent toAgent(UUID id) {
            String chosenModel = model == null || model.isBlank() ? null : model.strip();
            if (providerId != null && chosenModel == null) {
                throw new IllegalArgumentException("Enter a model of the chosen provider");
            }
            if (mcpServers.stream().map(McpChoice::serverId).distinct().count() < mcpServers.size()) {
                throw new IllegalArgumentException("An MCP server can be chosen only once");
            }
            return new Agent(id, name.strip(), description.strip(), instructions.strip(), active, providerId,
                    chosenModel, temperature, topP, maxTokens, tools, mcpServers, null);
        }
    }

    /** The web page makes them far smaller. */
    private static final int MAX_AVATAR_BYTES = 500_000;

    private final AgentRepository agents;
    private final KnowledgeService knowledge;
    private final ToolRegistry tools;

    AgentController(AgentRepository agents, KnowledgeService knowledge, ToolRegistry tools) {
        this.agents = agents;
        this.knowledge = knowledge;
        this.tools = tools;
    }

    @GetMapping("/agents")
    List<AgentSummary> listActive() {
        return agents.findAll().stream().filter(Agent::active)
                .map(agent -> new AgentSummary(agent.id(), agent.name(), agent.description(), agent.avatar())).toList();
    }

    /** Also for agents that are off, because old chats show them. The address has the version of the picture. */
    @GetMapping("/agents/{id}/avatar")
    ResponseEntity<byte[]> avatar(@PathVariable UUID id) {
        Picture picture = agents.avatar(id).orElseThrow(() -> new NotFoundException("Picture not found"));
        return ResponseEntity.ok().contentType(MediaType.parseMediaType(picture.type()))
                .cacheControl(CacheControl.maxAge(Duration.ofDays(365)).cachePrivate().immutable())
                .body(picture.data());
    }

    @GetMapping("/admin/agents")
    List<Agent> list() {
        return agents.findAll();
    }

    /** Names and descriptions of the built-in tools. */
    @GetMapping("/admin/tools")
    Map<String, String> tools() {
        return tools.descriptions();
    }

    @PostMapping("/admin/agents")
    @ResponseStatus(HttpStatus.CREATED)
    Agent create(@Valid @RequestBody AgentRequest request) {
        return save(request.toAgent(UUID.randomUUID()));
    }

    @PutMapping("/admin/agents/{id}")
    Agent update(@PathVariable UUID id, @Valid @RequestBody AgentRequest request) {
        requireAgent(id);
        return save(request.toAgent(id));
    }

    @PutMapping("/admin/agents/{id}/avatar")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void saveAvatar(@PathVariable UUID id, @RequestParam MultipartFile file) throws IOException {
        requireAgent(id);
        if (file.getSize() > MAX_AVATAR_BYTES) {
            throw new IllegalArgumentException("The picture of an agent can have up to 500 KB");
        }
        agents.saveAvatar(id, Picture.of(file.getBytes()));
    }

    @DeleteMapping("/admin/agents/{id}/avatar")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void deleteAvatar(@PathVariable UUID id) {
        agents.deleteAvatar(id);
    }

    @DeleteMapping("/admin/agents/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(@PathVariable UUID id) {
        requireAgent(id);
        knowledge.deleteAll(id);
        agents.delete(id);
    }

    private Agent save(Agent agent) {
        tools.find(agent.tools()); // Rejects unknown names.
        agents.save(agent);
        return agents.find(agent.id()).orElseThrow();
    }

    private void requireAgent(UUID id) {
        agents.find(id).orElseThrow(() -> new NotFoundException("Agent not found"));
    }
}
