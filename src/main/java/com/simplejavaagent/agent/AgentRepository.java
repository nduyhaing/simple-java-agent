package com.simplejavaagent.agent;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
public class AgentRepository {

    private static final String SELECT = """
            SELECT *, ARRAY(SELECT mcp_server_id FROM agent_mcp_server WHERE agent_id = agent.id) AS mcp_servers
            FROM agent
            """;

    private final JdbcClient jdbc;

    AgentRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public List<Agent> findAll() {
        return jdbc.sql(SELECT + " ORDER BY lower(name)").query(AgentRepository::map).list();
    }

    public Optional<Agent> find(UUID id) {
        return jdbc.sql(SELECT + " WHERE id = :id").param("id", id).query(AgentRepository::map).optional();
    }

    /** Creates the agent, or updates the one with the same id. */
    @Transactional
    public void save(Agent agent) {
        jdbc.sql("""
                INSERT INTO agent (id, name, description, instructions, active, provider_id, model, temperature,
                    max_tokens, tools)
                VALUES (:id, :name, :description, :instructions, :active, :providerId, :model, :temperature,
                    :maxTokens, string_to_array(:tools, ','))
                ON CONFLICT (id) DO UPDATE SET
                    name = excluded.name, description = excluded.description, instructions = excluded.instructions,
                    active = excluded.active, provider_id = excluded.provider_id, model = excluded.model,
                    temperature = excluded.temperature, max_tokens = excluded.max_tokens, tools = excluded.tools
                """)
                .param("id", agent.id()).param("name", agent.name()).param("description", agent.description())
                .param("instructions", agent.instructions()).param("active", agent.active())
                .param("providerId", agent.providerId()).param("model", agent.model())
                .param("temperature", agent.temperature()).param("maxTokens", agent.maxTokens())
                .param("tools", String.join(",", agent.tools()))
                .update();
        jdbc.sql("DELETE FROM agent_mcp_server WHERE agent_id = :id").param("id", agent.id()).update();
        for (UUID server : agent.mcpServers()) {
            jdbc.sql("INSERT INTO agent_mcp_server (agent_id, mcp_server_id) VALUES (:agent, :server)")
                    .param("agent", agent.id()).param("server", server).update();
        }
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
                row.getObject("max_tokens", Integer.class),
                List.of((String[]) row.getArray("tools").getArray()),
                List.of((UUID[]) row.getArray("mcp_servers").getArray()));
    }
}
