package com.simplejavaagent.chat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.simplejavaagent.account.Account;
import com.simplejavaagent.agent.Agent;
import com.simplejavaagent.agent.AgentRepository;
import com.simplejavaagent.chat.ChatService.Turn;
import com.simplejavaagent.chat.ConversationRepository.Conversation;
import com.simplejavaagent.chat.ConversationRepository.Role;
import com.simplejavaagent.chat.ConversationRepository.StoredMessage;
import com.simplejavaagent.knowledge.KnowledgeService;
import com.simplejavaagent.knowledge.KnowledgeService.Passage;
import com.simplejavaagent.mcp.McpConnector;
import com.simplejavaagent.mcp.McpServer;
import com.simplejavaagent.mcp.McpServerRepository;
import com.simplejavaagent.model.ChatModels;
import com.simplejavaagent.model.ChatModels.AgentModel;
import com.simplejavaagent.tools.ToolRegistry;
import com.simplejavaagent.usage.UsageRepository;
import com.simplejavaagent.web.NotFoundException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.metadata.ChatResponseMetadata;
import org.springframework.ai.chat.metadata.DefaultUsage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Flux;

class ChatServiceTest {

    /** Answers with fixed tokens and remembers what it was asked. */
    private static final class FakeModel implements ChatModel {

        private Prompt prompt;

        @Override
        public ChatResponse call(Prompt prompt) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Flux<ChatResponse> stream(Prompt prompt) {
            this.prompt = prompt;
            return Flux.just(token("Hello", 0, 0), token(" there", 12, 3));
        }

        private static ChatResponse token(String text, int promptTokens, int completionTokens) {
            return new ChatResponse(List.of(new Generation(new AssistantMessage(text))),
                    ChatResponseMetadata.builder().usage(new DefaultUsage(promptTokens, completionTokens)).build());
        }
    }

    private final AgentRepository agents = mock();
    private final ConversationRepository conversations = mock();
    private final KnowledgeService knowledge = mock();
    private final ToolRegistry tools = mock();
    private final McpServerRepository mcpServers = mock();
    private final McpConnector mcp = mock();
    private final ChatModels models = mock();
    private final UsageRepository usage = mock();
    private final FakeModel model = new FakeModel();
    private final ChatService chat =
            new ChatService(agents, conversations, knowledge, tools, mcpServers, mcp, models, usage, 2);

    private final Account account = new Account(UUID.randomUUID(), "person", "", Account.Role.USER, 100L);
    private final Agent agent = new Agent(UUID.randomUUID(), "Helper", "", "Be kind.", true, null, null, null, null,
            List.of(), List.of());
    private final Conversation conversation =
            new Conversation(UUID.randomUUID(), agent.id(), "Hi", OffsetDateTime.now());
    private final Turn turn = new Turn(account, agent, conversation, "Hi");
    private final List<ChatEvent> events = new ArrayList<>();

    @BeforeEach
    void setUp() {
        given(models.of(agent)).willReturn(new AgentModel("Default", "fake", model));
        given(conversations.addMessage(conversation.id(), Role.ASSISTANT, "Hello there")).willReturn(7L);
    }

    @Test
    void streamsAndStoresTheAnswerAndItsUsage() {
        chat.answer(turn, events::add);

        assertThat(events).containsExactly(
                new ChatEvent.Started(conversation.id(), "Hi"),
                new ChatEvent.Token("Hello"),
                new ChatEvent.Token(" there"),
                new ChatEvent.Done(7L));
        verify(conversations).addMessage(conversation.id(), Role.USER, "Hi");
        verify(usage).add(account.id(), agent.id(), "fake", 12, 3);
    }

    @Test
    void givesTheModelRecentHistoryAndPassages() {
        given(conversations.messages(conversation.id())).willReturn(List.of(
                new StoredMessage(1, Role.USER, "too old", null),
                new StoredMessage(2, Role.USER, "earlier question", null),
                new StoredMessage(3, Role.ASSISTANT, "earlier answer", null)));
        given(knowledge.search(agent.id(), "earlier question\nHi")).willReturn(List.of(new Passage("guide.pdf", "Say hello.")));

        chat.answer(turn, events::add);

        List<Message> sent = model.prompt.getInstructions();
        assertThat(sent).extracting(Message::getText).element(0).asString()
                .startsWith("Be kind.").contains("guide.pdf", "Say hello.");
        assertThat(sent.subList(1, sent.size())).extracting(Message::getText)
                .containsExactly("earlier question", "earlier answer", "Hi");
        assertThat(events).contains(new ChatEvent.Sources(List.of("guide.pdf")));
    }

    @Test
    void answersWithoutAnMcpServerThatIsDown() {
        McpServer server = new McpServer(UUID.randomUUID(), "Wiki", "http://localhost:1/mcp", null);
        given(mcpServers.findByAgent(agent.id())).willReturn(List.of(server));
        given(mcp.open(server)).willThrow(new IllegalStateException("refused"));

        chat.answer(turn, events::add);

        assertThat(events).contains(new ChatEvent.Notice("The tools of Wiki are not available"), new ChatEvent.Done(7L));
    }

    @Test
    void keepsWhatWasWrittenWhenThePersonStops() {
        assertThatThrownBy(() -> chat.answer(turn, event -> {
            if (event instanceof ChatEvent.Token) {
                throw new IllegalStateException("stopped");
            }
        })).hasMessage("stopped");

        verify(conversations).addMessage(conversation.id(), Role.ASSISTANT, "Hello");
    }

    @Test
    void refusesQuestionsOverTheDailyLimit() {
        given(usage.usedToday(account.id())).willReturn(100L);

        assertThatThrownBy(() -> chat.begin(account, agent.id(), null, "Hi"))
                .isInstanceOf(ResponseStatusException.class);
        verify(conversations, never()).create(any(), any(), any());
    }

    @Test
    void refusesInactiveAgentsAndForeignConversations() {
        Agent inactive = new Agent(UUID.randomUUID(), "Off", "", "x", false, null, null, null, null,
                List.of(), List.of());
        given(agents.find(inactive.id())).willReturn(Optional.of(inactive));

        assertThatThrownBy(() -> chat.begin(account, inactive.id(), null, "Hi")).isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> chat.begin(account, null, UUID.randomUUID(), "Hi"))
                .isInstanceOf(NotFoundException.class);
    }

    @Test
    void shortensTitles() {
        assertThat(ChatService.title("  Hello\n world ")).isEqualTo("Hello world");
        assertThat(ChatService.title("x".repeat(100))).hasSize(60).endsWith("…");
    }
}
