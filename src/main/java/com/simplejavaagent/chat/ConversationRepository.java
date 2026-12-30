package com.simplejavaagent.chat;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Conversations and their messages. People only ever reach their own, so lookups take the owner's id. */
@Repository
class ConversationRepository {

    enum Role { USER, ASSISTANT }

    enum Reaction { LIKE, DISLIKE }

    /** @param agentId null when the agent was deleted; the conversation can then be read but not continued */
    record Conversation(UUID id, UUID agentId, String title, OffsetDateTime createdAt) {
    }

    record StoredMessage(long id, Role role, String content, Reaction reaction) {
    }

    private final JdbcClient jdbc;

    ConversationRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    List<Conversation> findAll(UUID owner) {
        return jdbc.sql("SELECT * FROM conversation WHERE account_id = :owner ORDER BY created_at DESC, id")
                .param("owner", owner).query(Conversation.class).list();
    }

    Optional<Conversation> find(UUID id, UUID owner) {
        return jdbc.sql("SELECT * FROM conversation WHERE id = :id AND account_id = :owner")
                .param("id", id).param("owner", owner).query(Conversation.class).optional();
    }

    Conversation create(UUID owner, UUID agentId, String title) {
        return jdbc.sql("""
                INSERT INTO conversation (id, account_id, agent_id, title)
                VALUES (:id, :owner, :agentId, :title) RETURNING *
                """)
                .param("id", UUID.randomUUID()).param("owner", owner).param("agentId", agentId).param("title", title)
                .query(Conversation.class).single();
    }

    boolean rename(UUID id, UUID owner, String title) {
        return jdbc.sql("UPDATE conversation SET title = :title WHERE id = :id AND account_id = :owner")
                .param("id", id).param("owner", owner).param("title", title).update() > 0;
    }

    boolean delete(UUID id, UUID owner) {
        return jdbc.sql("DELETE FROM conversation WHERE id = :id AND account_id = :owner")
                .param("id", id).param("owner", owner).update() > 0;
    }

    List<StoredMessage> messages(UUID conversationId) {
        return jdbc.sql("SELECT id, role, content, reaction FROM message WHERE conversation_id = :id ORDER BY id")
                .param("id", conversationId).query(StoredMessage.class).list();
    }

    /** Adds a message and returns its id. */
    long addMessage(UUID conversationId, Role role, String content) {
        return jdbc.sql("""
                INSERT INTO message (conversation_id, role, content) VALUES (:id, :role, :content) RETURNING id
                """)
                .param("id", conversationId).param("role", role.name()).param("content", content)
                .query(Long.class).single();
    }

    /** Sets or, with null, removes the reaction to an answer. */
    boolean react(long messageId, UUID owner, Reaction reaction) {
        return jdbc.sql("""
                UPDATE message SET reaction = :reaction
                FROM conversation c
                WHERE message.id = :id AND role = 'ASSISTANT' AND c.id = conversation_id AND c.account_id = :owner
                """)
                .param("id", messageId).param("owner", owner)
                .param("reaction", reaction == null ? null : reaction.name())
                .update() > 0;
    }
}
