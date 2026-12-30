package com.simplejavaagent.knowledge;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.simplejavaagent.knowledge.StoredDocument.Source;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class DocumentRepository {

    private static final String COLUMNS = "id, agent_id, name, source, address, active, status, error, created_at";

    private final JdbcClient jdbc;

    DocumentRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    List<StoredDocument> findByAgent(UUID agentId) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM document WHERE agent_id = :agentId ORDER BY created_at, id")
                .param("agentId", agentId).query(StoredDocument.class).list();
    }

    Optional<StoredDocument> find(UUID id) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM document WHERE id = :id")
                .param("id", id).query(StoredDocument.class).optional();
    }

    Optional<StoredDocument> nextWaiting() {
        return jdbc.sql("SELECT " + COLUMNS + " FROM document WHERE status = 'WAITING' ORDER BY created_at LIMIT 1")
                .query(StoredDocument.class).optional();
    }

    /** What a file or text holds, or nothing if it has been read. */
    Optional<byte[]> content(UUID id) {
        return jdbc.sql("SELECT content FROM document WHERE id = :id AND content IS NOT NULL")
                .param("id", id).query((row, index) -> row.getBytes(1)).optional();
    }

    /** Adds a document that waits to be read. */
    StoredDocument add(UUID agentId, String name, Source source, String address, byte[] content) {
        return jdbc.sql("""
                INSERT INTO document (id, agent_id, name, source, address, content, status)
                VALUES (:id, :agentId, :name, :source, :address, :content, 'WAITING')
                RETURNING\s""" + COLUMNS)
                .param("id", UUID.randomUUID()).param("agentId", agentId).param("name", name)
                .param("source", source.name()).param("address", address).param("content", content)
                .query(StoredDocument.class).single();
    }

    boolean update(UUID id, String name, boolean active) {
        return jdbc.sql("UPDATE document SET name = :name, active = :active WHERE id = :id")
                .param("id", id).param("name", name).param("active", active).update() > 0;
    }

    /** Changes a name that nobody has changed in the meantime. */
    void rename(UUID id, String current, String name) {
        jdbc.sql("UPDATE document SET name = :name WHERE id = :id AND name = :current")
                .param("id", id).param("current", current).param("name", name).update();
    }

    void readAgain(UUID id) {
        jdbc.sql("UPDATE document SET status = 'WAITING', error = NULL WHERE id = :id").param("id", id).update();
    }

    /** Returns false when the document was deleted in the meantime. */
    boolean markReady(UUID id) {
        return jdbc.sql("UPDATE document SET status = 'READY', error = NULL, content = NULL WHERE id = :id")
                .param("id", id).update() > 0;
    }

    void markFailed(UUID id, String error) {
        jdbc.sql("UPDATE document SET status = 'FAILED', error = :error WHERE id = :id")
                .param("id", id).param("error", error).update();
    }

    boolean delete(UUID id) {
        return jdbc.sql("DELETE FROM document WHERE id = :id").param("id", id).update() > 0;
    }

    void deleteByAgent(UUID agentId) {
        jdbc.sql("DELETE FROM document WHERE agent_id = :agentId").param("agentId", agentId).update();
    }
}
