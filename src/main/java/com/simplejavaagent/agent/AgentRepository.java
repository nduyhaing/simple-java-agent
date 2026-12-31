package com.simplejavaagent.agent;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.simplejavaagent.agent.Agent.McpChoice;
import com.simplejavaagent.web.Picture;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
public class AgentRepository {

    private static final String SELECT = """
            SELECT agent.*, avatar.version AS avatar FROM agent LEFT JOIN avatar ON avatar.agent_id = agent.id
            """;

    private final JdbcClient jdbc;

    AgentRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public List<Agent> findAll() {
        return jdbc.sql(SELECT + "ORDER BY lower(name)").query(AgentRepository::map).list().stream()
                .map(this::withMcpServers).toList();
    }

    public Optional<Agent> find(UUID id) {
        return jdbc.sql(SELECT + "WHERE id = :id").param("id", id).query(AgentRepository::map).optional()
                .map(this::withMcpServers);
    }

    /** Creates the agent, or updates the one with the same id. Its picture stays as it is. */
    @Transactional
    public void save(Agent agent) {
        jdbc.sql("""
                INSERT INTO agent (id, name, description, instructions, active, provider_id, model, temperature,
                    top_p, max_tokens, tools)
                VALUES (:id, :name, :description, :instructions, :active, :providerId, :model, :temperature,
                    :topP, :maxTokens, string_to_array(:tools, ','))
                ON CONFLICT (id) DO UPDATE SET
                    name = excluded.name, description = excluded.description, instructions = excluded.instructions,
                    active = excluded.active, provider_id = excluded.provider_id, model = excluded.model,
                    temperature = excluded.temperature, top_p = excluded.top_p, max_tokens = excluded.max_tokens,
                    tools = excluded.tools
                """)
                .param("id", agent.id()).param("name", agent.name()).param("description", agent.description())
                .param("instructions", agent.instructions()).param("active", agent.active())
                .param("providerId", agent.providerId()).param("model", agent.model())
                .param("temperature", agent.temperature()).param("topP", agent.topP())
                .param("maxTokens", agent.maxTokens())
                .param("tools", String.join(",", agent.tools()))
                .update();
        jdbc.sql("DELETE FROM agent_mcp_server WHERE agent_id = :id").param("id", agent.id()).update();
        for (McpChoice choice : agent.mcpServers()) {
            jdbc.sql("""
                    INSERT INTO agent_mcp_server (agent_id, mcp_server_id, tools)
                    VALUES (:agent, :server, string_to_array(:tools, ','))
                    """)
                    .param("agent", agent.id()).param("server", choice.serverId())
                    .param("tools", choice.tools() == null ? null : String.join(",", choice.tools()))
                    .update();
        }
    }

    /** Runs after the query for the agents, not during it: that would take two connections at once. */
    private Agent withMcpServers(Agent agent) {
        List<McpChoice> choices = jdbc.sql("SELECT mcp_server_id, tools FROM agent_mcp_server WHERE agent_id = :id ORDER BY mcp_server_id")
                .param("id", agent.id())
                .query((row, index) -> new McpChoice(row.getObject("mcp_server_id", UUID.class),
                        row.getArray("tools") == null ? null : List.of((String[]) row.getArray("tools").getArray())))
                .list();
        return new Agent(agent.id(), agent.name(), agent.description(), agent.instructions(), agent.active(),
                agent.providerId(), agent.model(), agent.temperature(), agent.topP(), agent.maxTokens(), agent.tools(),
                choices, agent.avatar());
    }

    Optional<Picture> avatar(UUID id) {
        return jdbc.sql("SELECT type, data FROM avatar WHERE agent_id = :id").param("id", id)
                .query((row, index) -> new Picture(row.getString("type"), row.getBytes("data"))).optional();
    }

    void saveAvatar(UUID id, Picture picture) {
        jdbc.sql("""
                INSERT INTO avatar (agent_id, version, type, data) VALUES (:id, gen_random_uuid(), :type, :data)
                ON CONFLICT (agent_id) DO UPDATE SET
                    version = excluded.version, type = excluded.type, data = excluded.data
                """)
                .param("id", id).param("type", picture.type()).param("data", picture.data()).update();
    }

    void deleteAvatar(UUID id) {
        jdbc.sql("DELETE FROM avatar WHERE agent_id = :id").param("id", id).update();
    }

    public void delete(UUID id) {
        jdbc.sql("DELETE FROM agent WHERE id = :id").param("id", id).update();
    }

    private static Agent map(ResultSet row, int index) throws SQLException {
        return new Agent(
                row.getObject("id", UUID.class),
                row.getString("name"),
                row.getString("description"),
                row.getString("instructions"),
                row.getBoolean("active"),
                row.getObject("provider_id", UUID.class),
                row.getString("model"),
                row.getObject("temperature", Double.class),
                row.getObject("top_p", Double.class),
                row.getObject("max_tokens", Integer.class),
                List.of((String[]) row.getArray("tools").getArray()),
                List.of(),
                row.getObject("avatar", UUID.class));
    }
}
