package com.simplejavaagent.chat;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.simplejavaagent.web.Picture;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

/** Conversations and their messages. People only ever reach their own, so lookups take the owner's id. */
@Repository
class ConversationRepository {

    enum Role { USER, ASSISTANT }

    enum Reaction { LIKE, DISLIKE }

    /** @param agentId null when the agent was deleted; the conversation can then be read but not continued */
    record Conversation(UUID id, UUID agentId, String title, OffsetDateTime createdAt) {
    }

    /** @param pictures ids of the attached pictures */
    record StoredMessage(long id, Role role, String content, Reaction reaction, List<UUID> pictures) {
    }

    /** What a model remembers of a conversation: a summary, and all messages after it. */
    record Memory(String summary, List<StoredMessage> messages) {
    }

    private static final String SELECT_MESSAGES = """
            SELECT id, role, content, reaction,
                ARRAY(SELECT p.id FROM picture p WHERE p.message_id = message.id ORDER BY position) AS pictures
            FROM message
            """;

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
        return jdbc.sql(SELECT_MESSAGES + " WHERE conversation_id = :id ORDER BY id")
                .param("id", conversationId).query(ConversationRepository::mapMessage).list();
    }

    Memory memory(UUID conversationId) {
        String summary = jdbc.sql("SELECT summary FROM conversation WHERE id = :id")
                .param("id", conversationId).query(String.class).optional().orElse("");
        return new Memory(summary, jdbc.sql(SELECT_MESSAGES + """
                 WHERE conversation_id = :id
                    AND id > (SELECT summary_until FROM conversation WHERE id = :id)
                ORDER BY id
                """).param("id", conversationId).query(ConversationRepository::mapMessage).list());
    }

    /** Saves a summary of all messages up to {@code until}, unless a later one is already there. */
    void summarize(UUID conversationId, String summary, long until) {
        jdbc.sql("""
                UPDATE conversation SET summary = :summary, summary_until = :until
                WHERE id = :id AND summary_until < :until
                """).param("id", conversationId).param("summary", summary).param("until", until).update();
    }

    /** Changes a title that nobody has changed in the meantime. */
    boolean replaceTitle(UUID id, String current, String title) {
        return jdbc.sql("UPDATE conversation SET title = :title WHERE id = :id AND title = :current")
                .param("id", id).param("current", current).param("title", title).update() > 0;
    }

    /** Adds a message and returns its id. */
    long addMessage(UUID conversationId, Role role, String content) {
        return jdbc.sql("""
                INSERT INTO message (conversation_id, role, content) VALUES (:id, :role, :content) RETURNING id
                """)
                .param("id", conversationId).param("role", role.name()).param("content", content)
                .query(Long.class).single();
    }

    /** Adds a question with its pictures. */
    @Transactional
    public void addQuestion(UUID conversationId, String question, List<Picture> pictures) {
        long messageId = addMessage(conversationId, Role.USER, question);
        for (int position = 0; position < pictures.size(); position++) {
            Picture picture = pictures.get(position);
            jdbc.sql("""
                    INSERT INTO picture (id, message_id, position, type, data)
                    VALUES (:id, :messageId, :position, :type, :data)
                    """)
                    .param("id", UUID.randomUUID()).param("messageId", messageId).param("position", position)
                    .param("type", picture.type()).param("data", picture.data())
                    .update();
        }
    }

    List<Picture> pictures(long messageId) {
        return jdbc.sql("SELECT type, data FROM picture WHERE message_id = :id ORDER BY position")
                .param("id", messageId).query(ConversationRepository::mapPicture).list();
    }

    Optional<Picture> picture(UUID id, UUID owner) {
        return jdbc.sql("""
                SELECT p.type, p.data FROM picture p
                JOIN message m ON m.id = p.message_id JOIN conversation c ON c.id = m.conversation_id
                WHERE p.id = :id AND c.account_id = :owner
                """).param("id", id).param("owner", owner).query(ConversationRepository::mapPicture).optional();
    }

    static Picture mapPicture(ResultSet row, int index) throws SQLException {
        return new Picture(row.getString("type"), row.getBytes("data"));
    }

    static StoredMessage mapMessage(ResultSet row, int index) throws SQLException {
        String reaction = row.getString("reaction");
        return new StoredMessage(row.getLong("id"), Role.valueOf(row.getString("role")), row.getString("content"),
                reaction == null ? null : Reaction.valueOf(reaction),
                List.of((UUID[]) row.getArray("pictures").getArray()));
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
