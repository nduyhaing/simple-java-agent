package com.simplejavaagent.chat;

import java.security.SecureRandom;
import java.time.OffsetDateTime;
import java.util.Base64;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.simplejavaagent.chat.ConversationRepository.StoredMessage;
import com.simplejavaagent.web.Picture;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Links that show a conversation, as it was when the link was made, to anyone who has them. */
@Repository
class ShareRepository {

    private static final int TOKEN_BYTES = 24;

    record Share(String token, OffsetDateTime expiresAt) {
    }

    record SharedConversation(String title, List<StoredMessage> messages) {
    }

    private record Found(UUID conversationId, String title, long lastMessageId) {
    }

    private final JdbcClient jdbc;
    private final SecureRandom random = new SecureRandom();

    ShareRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** Returns nothing when the conversation has no messages. */
    Optional<Share> create(UUID conversationId, int days) {
        byte[] token = new byte[TOKEN_BYTES];
        random.nextBytes(token);
        return jdbc.sql("""
                INSERT INTO share (token, conversation_id, last_message_id, expires_at)
                SELECT :token, conversation_id, max(id), now() + make_interval(days => :days)
                FROM message WHERE conversation_id = :id GROUP BY conversation_id
                RETURNING token, expires_at
                """)
                .param("token", Base64.getUrlEncoder().withoutPadding().encodeToString(token))
                .param("id", conversationId).param("days", days)
                .query(Share.class).optional();
    }

    void deleteAll(UUID conversationId) {
        jdbc.sql("DELETE FROM share WHERE conversation_id = :id").param("id", conversationId).update();
    }

    Optional<SharedConversation> open(String token) {
        return jdbc.sql("""
                SELECT s.conversation_id, c.title, s.last_message_id
                FROM share s JOIN conversation c ON c.id = s.conversation_id
                WHERE s.token = :token AND s.expires_at > now()
                """)
                .param("token", token).query(Found.class).optional()
                .map(found -> new SharedConversation(found.title(), jdbc.sql("""
                        SELECT id, role, content, NULL AS reaction,
                            ARRAY(SELECT p.id FROM picture p WHERE p.message_id = message.id ORDER BY position)
                                AS pictures
                        FROM message
                        WHERE conversation_id = :id AND id <= :last ORDER BY id
                        """)
                        .param("id", found.conversationId()).param("last", found.lastMessageId())
                        .query(ConversationRepository::mapMessage).list()));
    }

    Optional<Picture> picture(String token, UUID id) {
        return jdbc.sql("""
                SELECT p.type, p.data
                FROM share s JOIN message m ON m.conversation_id = s.conversation_id AND m.id <= s.last_message_id
                JOIN picture p ON p.message_id = m.id
                WHERE s.token = :token AND s.expires_at > now() AND p.id = :id
                """).param("token", token).param("id", id).query(ConversationRepository::mapPicture).optional();
    }
}
