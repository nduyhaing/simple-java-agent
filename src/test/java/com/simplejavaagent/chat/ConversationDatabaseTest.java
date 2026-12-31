package com.simplejavaagent.chat;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.UUID;

import com.simplejavaagent.DatabaseTest;
import com.simplejavaagent.account.Account.Role;
import com.simplejavaagent.agent.Agent;
import com.simplejavaagent.agent.AgentRepository;
import com.simplejavaagent.chat.ConversationRepository.Conversation;
import com.simplejavaagent.chat.ConversationRepository.Reaction;
import com.simplejavaagent.chat.ConversationRepository.StoredMessage;
import com.simplejavaagent.chat.ShareRepository.Share;
import com.simplejavaagent.web.Picture;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class ConversationDatabaseTest extends DatabaseTest {

    @Autowired
    private ConversationRepository conversations;

    @Autowired
    private ShareRepository shares;

    @Autowired
    private AgentRepository agents;

    private UUID owner;
    private UUID stranger;
    private UUID id;

    @BeforeEach
    void startConversation() {
        owner = account("owner", Role.USER).id();
        stranger = account("stranger", Role.ADMIN).id();
        id = conversations.create(owner, assistant(), "Title").id();
    }

    @Test
    void onlyTheOwnerReachesAConversation() {
        conversations.addQuestion(id, "What is this?", List.of(new Picture("image/png", new byte[] {1, 2})));
        long answer = conversations.addMessage(id, ConversationRepository.Role.ASSISTANT, "A cat");
        UUID picture = conversations.messages(id).getFirst().pictures().getFirst();

        assertThat(conversations.findAll(stranger)).isEmpty();
        assertThat(conversations.find(id, stranger)).isEmpty();
        assertThat(conversations.picture(picture, stranger)).isEmpty();
        assertThat(conversations.react(answer, stranger, Reaction.LIKE)).isFalse();
        assertThat(conversations.rename(id, stranger, "Mine")).isFalse();
        assertThat(conversations.delete(id, stranger)).isFalse();

        assertThat(conversations.findAll(owner)).extracting(Conversation::title).containsExactly("Title");
        assertThat(conversations.picture(picture, owner)).get().extracting(Picture::data).isEqualTo(new byte[] {1, 2});
        assertThat(conversations.react(answer, owner, Reaction.LIKE)).isTrue();
        assertThat(conversations.messages(id)).extracting(StoredMessage::reaction).containsExactly(null, Reaction.LIKE);
        assertThat(conversations.delete(id, owner)).isTrue();
        assertThat(jdbc.sql("SELECT count(*) FROM picture").query(Long.class).single()).isZero();
    }

    @Test
    void remembersTheSummaryAndTheMessagesAfterIt() {
        long first = conversations.addMessage(id, ConversationRepository.Role.USER, "one");
        long second = conversations.addMessage(id, ConversationRepository.Role.ASSISTANT, "two");
        conversations.addMessage(id, ConversationRepository.Role.USER, "three");

        conversations.summarize(id, "one and two", second);
        conversations.summarize(id, "too late", first);

        assertThat(conversations.memory(id).summary()).isEqualTo("one and two");
        assertThat(conversations.memory(id).messages()).extracting(StoredMessage::content).containsExactly("three");
    }

    @Test
    void sharesWhatWasThereWhenTheLinkWasMade() {
        assertThat(shares.create(id, 7)).isEmpty();
        conversations.addQuestion(id, "before", List.of(new Picture("image/png", new byte[] {1})));
        Share share = shares.create(id, 7).orElseThrow();
        conversations.addQuestion(id, "after", List.of(new Picture("image/png", new byte[] {2})));
        List<StoredMessage> all = conversations.messages(id);

        assertThat(shares.open(share.token()).orElseThrow().messages()).extracting(StoredMessage::content)
                .containsExactly("before");
        assertThat(shares.picture(share.token(), all.getFirst().pictures().getFirst())).isPresent();
        assertThat(shares.picture(share.token(), all.getLast().pictures().getFirst())).isEmpty();

        jdbc.sql("UPDATE share SET expires_at = now() - interval '1 second'").update();
        assertThat(shares.open(share.token())).isEmpty();
        assertThat(shares.picture(share.token(), all.getFirst().pictures().getFirst())).isEmpty();
    }

    @Test
    void staysWhenItsAgentIsDeleted() {
        Agent agent = new Agent(UUID.randomUUID(), "Helper", "", "Help", true, null, null, null, null, null, List.of(), List.of(), null);
        agents.save(agent);
        UUID other = conversations.create(owner, agent.id(), "Other").id();

        agents.delete(agent.id());

        assertThat(conversations.find(other, owner)).get().extracting(Conversation::agentId).isNull();
    }
}
