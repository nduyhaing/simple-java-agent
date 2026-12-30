package com.simplejavaagent.mcp;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.simplejavaagent.account.SecretBox;
import com.simplejavaagent.mcp.McpServer.Transport;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class McpServerRepository {

    private final JdbcClient jdbc;
    private final SecretBox secrets;

    McpServerRepository(JdbcClient jdbc, SecretBox secrets) {
        this.jdbc = jdbc;
        this.secrets = secrets;
    }

    List<McpServer> findAll() {
        return jdbc.sql("SELECT * FROM mcp_server ORDER BY lower(name)").query(this::map).list();
    }

    public List<McpServer> findByAgent(UUID agentId) {
        return jdbc.sql("""
                SELECT s.* FROM mcp_server s JOIN agent_mcp_server a ON a.mcp_server_id = s.id
                WHERE a.agent_id = :agentId ORDER BY lower(s.name)
                """).param("agentId", agentId).query(this::map).list();
    }

    Optional<McpServer> find(UUID id) {
        return jdbc.sql("SELECT * FROM mcp_server WHERE id = :id").param("id", id).query(this::map).optional();
    }

    /** Creates the server, or updates the one with the same id. */
    void save(McpServer server) {
        jdbc.sql("""
                INSERT INTO mcp_server (id, name, transport, url, header, token)
                VALUES (:id, :name, :transport, :url, :header, :token)
                ON CONFLICT (id) DO UPDATE SET name = excluded.name, transport = excluded.transport,
                    url = excluded.url, header = excluded.header, token = excluded.token
                """)
                .param("id", server.id()).param("name", server.name()).param("url", server.url())
                .param("transport", server.transport().name()).param("header", server.header())
                .param("token", secrets.encrypt(server.token()))
                .update();
    }

    boolean delete(UUID id) {
        return jdbc.sql("DELETE FROM mcp_server WHERE id = :id").param("id", id).update() > 0;
    }

    private McpServer map(ResultSet row, int index) throws SQLException {
        return new McpServer(row.getObject("id", UUID.class), row.getString("name"),
                Transport.valueOf(row.getString("transport")), row.getString("url"), row.getString("header"),
                secrets.decrypt(row.getString("token")));
    }
}
