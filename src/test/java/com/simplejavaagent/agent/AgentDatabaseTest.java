package com.simplejavaagent.agent;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.IntStream;

import com.simplejavaagent.DatabaseTest;
import com.simplejavaagent.account.Account.Role;
import com.simplejavaagent.agent.Agent.McpChoice;
import com.simplejavaagent.mcp.McpServerRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class AgentDatabaseTest extends DatabaseTest {

    @Autowired
    private AgentRepository agents;

    @Autowired
    private McpServerRepository mcpServers;

    @Test
    void savesAgentsWithTheirTools() throws Exception {
        mvc.perform(post("/api/admin/mcp-servers").with(user(account("admin", Role.ADMIN))).with(csrf())
                        .contentType(APPLICATION_JSON).content("""
                                {"name": "Notes", "transport": "SSE", "url": "http://localhost/sse", "header": "X-Key",
                                 "token": "very secret"}"""))
                .andExpect(status().is2xxSuccessful());
        UUID notes = serverId("Notes");
        UUID web = serverId("Web tools");
        Agent agent = agent(List.of("weather"), List.of(new McpChoice(notes, List.of("read", "write"))));

        agents.save(agent);
        assertThat(agents.find(agent.id())).contains(agent);
        assertThat(mcpServers.findByAgent(agent.id())).singleElement().satisfies(server -> {
            assertThat(server.token()).isEqualTo("very secret");
            assertThat(server.header()).isEqualTo("X-Key");
        });
        assertThat(jdbc.sql("SELECT token FROM mcp_server WHERE id = :id").param("id", notes).query(String.class)
                .single()).doesNotContain("secret");

        // All tools of a server, now and later, are not the same as none.
        Agent changed = new Agent(agent.id(), "Changed", "", "Be brief", false, null, null, null, null, List.of(),
                List.of(new McpChoice(web, null)));
        agents.save(changed);
        assertThat(agents.find(agent.id())).contains(changed);
        assertThat(agents.findAll()).extracting(Agent::name).containsExactly("Assistant", "Changed");
    }

    @Test
    void manyPeopleCanAskForAgentsAtOnce() {
        try (ExecutorService people = Executors.newVirtualThreadPerTaskExecutor()) {
            List<Future<List<Agent>>> answers = IntStream.range(0, 30)
                    .mapToObj(number -> people.submit(agents::findAll)).toList();

            assertThat(answers).allSatisfy(answer -> assertThat(answer.get()).hasSize(1));
        }
    }

    private UUID serverId(String name) {
        return jdbc.sql("SELECT id FROM mcp_server WHERE name = :name").param("name", name).query(UUID.class).single();
    }

    private static Agent agent(List<String> tools, List<McpChoice> mcpServers) {
        return new Agent(UUID.randomUUID(), "Helper", "Helps", "Be kind", true, null, "model", 0.5, 200, tools,
                mcpServers);
    }
}
