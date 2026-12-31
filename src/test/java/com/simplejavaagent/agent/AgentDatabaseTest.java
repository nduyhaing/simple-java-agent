package com.simplejavaagent.agent;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.IntStream;

import com.simplejavaagent.DatabaseTest;
import com.simplejavaagent.account.Account;
import com.simplejavaagent.account.Account.Role;
import com.simplejavaagent.agent.Agent.McpChoice;
import com.simplejavaagent.mcp.McpServerRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;
import org.springframework.test.web.servlet.ResultActions;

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
        Agent changed = new Agent(agent.id(), "Changed", "", "Be brief", false, null, null, null, null, null, List.of(),
                List.of(new McpChoice(web, null)), null);
        agents.save(changed);
        assertThat(agents.find(agent.id())).contains(changed);
        assertThat(agents.findAll()).extracting(Agent::name).containsExactly("Assistant", "Changed");
    }

    @Test
    void showsThePictureOfAnAgentToEveryoneWhoCanChat() throws Exception {
        Account admin = account("admin", Role.ADMIN);
        Account person = account("person", Role.USER);
        UUID id = assistant();
        byte[] png = HexFormat.of().parseHex("89504e470d0a1a0a00");

        mvc.perform(get("/api/agents/{id}/avatar", id).with(user(person))).andExpect(status().isNotFound());
        send(id, png, person).andExpect(status().isForbidden());
        send(id, "<svg/>".getBytes(), admin).andExpect(status().isBadRequest());
        send(id, Arrays.copyOf(png, 500_001), admin).andExpect(status().isBadRequest());
        send(UUID.randomUUID(), png, admin).andExpect(status().isNotFound());
        send(id, png, admin).andExpect(status().isNoContent());

        Agent agent = agents.find(id).orElseThrow();
        mvc.perform(get("/api/agents").with(user(person)))
                .andExpect(jsonPath("$[0].avatar").value(agent.avatar().toString()));
        mvc.perform(get("/api/agents/{id}/avatar", id)).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/agents/{id}/avatar", id).with(user(person))).andExpect(status().isOk())
                .andExpect(content().contentType("image/png")).andExpect(content().bytes(png))
                .andExpect(header().string("Cache-Control", containsString("private")));

        agents.save(agent); // Changing other settings keeps the picture.
        assertThat(agents.find(id)).contains(agent);
        send(id, png, admin);
        assertThat(agents.find(id).orElseThrow().avatar()).isNotNull().isNotEqualTo(agent.avatar());

        mvc.perform(delete("/api/admin/agents/{id}/avatar", id).with(user(admin)).with(csrf()))
                .andExpect(status().isNoContent());
        assertThat(agents.find(id).orElseThrow().avatar()).isNull();
    }

    private ResultActions send(UUID id, byte[] picture, Account account) throws Exception {
        return mvc.perform(multipart(HttpMethod.PUT, "/api/admin/agents/{id}/avatar", id)
                .file("file", picture).with(user(account)).with(csrf()));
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
        return new Agent(UUID.randomUUID(), "Helper", "Helps", "Be kind", true, null, "model", 0.5, 0.9, 200, tools,
                mcpServers, null);
    }
}
