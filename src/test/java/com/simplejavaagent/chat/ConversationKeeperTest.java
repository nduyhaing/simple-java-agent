package com.simplejavaagent.chat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import java.util.stream.LongStream;

import com.simplejavaagent.account.Account;
import com.simplejavaagent.agent.Agent;
import com.simplejavaagent.chat.ChatService.Turn;
import com.simplejavaagent.chat.ConversationRepository.Conversation;
import com.simplejavaagent.chat.ConversationRepository.Memory;
import com.simplejavaagent.chat.ConversationRepository.Role;
import com.simplejavaagent.chat.ConversationRepository.StoredMessage;
import com.simplejavaagent.model.ChatModels;
import com.simplejavaagent.model.ChatModels.AgentModel;
import com.simplejavaagent.usage.UsageRepository;
import com.simplejavaagent.usage.UsageRepository.Purpose;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.metadata.ChatResponseMetadata;
import org.springframework.ai.chat.metadata.DefaultUsage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;

class ConversationKeeperTest {

    private final ConversationRepository conversations = mock();
    private final ChatModels models = mock();
    private final UsageRepository usage = mock();
    private final ChatModel model = mock();
    /** Sums up when there are more than 6 messages or 1000 characters, and keeps 3 or 4. */
    private final ConversationKeeper keeper = new ConversationKeeper(conversations, models, usage, 6, 1000, 3);

    private final Account account = new Account(UUID.randomUUID(), "person", null, "", Account.Role.USER, null, true);
    private final Agent agent = new Agent(UUID.randomUUID(), "Helper", "", "Be kind.", true, null, null, null, null, null,
            List.of(), List.of(), null);
    private final Conversation conversation =
            new Conversation(UUID.randomUUID(), agent.id(), "What is a cat", OffsetDateTime.now());
    private final Turn turn = new Turn(account, agent, conversation, true, "What is a cat", List.of());

    @BeforeEach
    void setUp() {
        given(models.of(agent)).willReturn(new AgentModel("Default", "fake", model));
        given(conversations.replaceTitle(any(), any(), any())).willReturn(true);
    }

    @Test
    void findsATitleForANewConversation() {
        given(conversations.messages(conversation.id())).willReturn(messages(2, "text"));
        modelAnswers("\"All about cats\"");

        assertThat(keeper.title(turn)).contains("All about cats");
        verify(conversations).replaceTitle(conversation.id(), "What is a cat", "All about cats");
        verify(usage).add(account.id(), agent.id(), "fake", Purpose.TITLE, 12, 3);
    }

    @Test
    void keepsTheTitleOfAnOlderConversation() {
        assertThat(keeper.title(new Turn(account, agent, conversation, false, "More", List.of()))).isEmpty();
        verifyNoInteractions(model);
    }

    @Test
    void goesOnWithoutATitleWhenTheModelFails() {
        given(conversations.messages(conversation.id())).willReturn(messages(2, "text"));
        given(model.call(any(Prompt.class))).willThrow(new IllegalStateException("down"));

        assertThat(keeper.title(turn)).isEmpty();
        verify(conversations, never()).replaceTitle(any(), any(), any());
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', quoteCharacter = '`', value = {
            "Title: Cats and dogs|Cats and dogs", "**Cats**|Cats", "\"Cats\".|Cats",
            "What is a cat?|What is a cat?", "Thời tiết ở Huế|Thời tiết ở Huế"})
    void cleansTitles(String answer, String title) {
        assertThat(ConversationKeeper.cleanTitle("\n" + answer + "\nMore text")).isEqualTo(title);
    }

    @Test
    void shortensTitles() {
        assertThat(ConversationKeeper.firstTitle("  Hello\n world ")).isEqualTo("Hello world");
        assertThat(ConversationKeeper.firstTitle("x".repeat(100))).hasSize(60).endsWith("…");
    }

    @Test
    void leavesShortConversationsAlone() {
        given(conversations.memory(conversation.id())).willReturn(new Memory("", messages(6, "text")));

        keeper.summarize(turn);

        verifyNoInteractions(model);
    }

    @Test
    void sumsUpOlderMessagesTogetherWithTheEarlierSummary() {
        given(conversations.memory(conversation.id())).willReturn(new Memory("Likes tea.", messages(8, "text")));
        modelAnswers("Likes tea and cats.");

        keeper.summarize(turn);

        // Of 8 messages, 5 to 8 stay, because what stays must start with a question.
        verify(conversations).summarize(conversation.id(), "Likes tea and cats.", 4);
        ArgumentCaptor<Prompt> prompt = ArgumentCaptor.captor();
        verify(model).call(prompt.capture());
        assertThat(prompt.getValue().getContents()).contains("Likes tea.", "text 4").doesNotContain("text 5");
    }

    @Test
    void sumsUpFewLongMessagesToo() {
        given(conversations.memory(conversation.id())).willReturn(new Memory("", messages(6, "x".repeat(300))));
        modelAnswers("Summary");

        keeper.summarize(turn);

        verify(conversations).summarize(conversation.id(), "Summary", 2);
    }

    @Test
    void keepsAllMessagesWhenTheModelSaysNothing() {
        given(conversations.memory(conversation.id())).willReturn(new Memory("", messages(8, "text")));
        modelAnswers(" ");

        keeper.summarize(turn);

        verify(conversations, never()).summarize(any(), any(), anyLong());
    }

    private void modelAnswers(String text) {
        given(model.call(any(Prompt.class))).willReturn(new ChatResponse(
                List.of(new Generation(new AssistantMessage(text))),
                ChatResponseMetadata.builder().usage(new DefaultUsage(12, 3)).build()));
    }

    /** Questions and answers in turn, with ids from 1. */
    private static List<StoredMessage> messages(int count, String text) {
        return LongStream.rangeClosed(1, count).mapToObj(id -> new StoredMessage(id,
                id % 2 == 1 ? Role.USER : Role.ASSISTANT, text + " " + id, null, List.of())).toList();
    }
}
