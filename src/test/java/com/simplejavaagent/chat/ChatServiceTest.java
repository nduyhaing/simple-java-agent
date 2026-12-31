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
import com.simplejavaagent.agent.Agent.McpChoice;
import com.simplejavaagent.agent.AgentRepository;
import com.simplejavaagent.chat.ChatService.Turn;
import com.simplejavaagent.chat.ConversationRepository.Conversation;
import com.simplejavaagent.chat.ConversationRepository.Memory;
import com.simplejavaagent.chat.ConversationRepository.Role;
import com.simplejavaagent.chat.ConversationRepository.StoredMessage;
import com.simplejavaagent.knowledge.KnowledgeService;
import com.simplejavaagent.knowledge.KnowledgeService.Passage;
import com.simplejavaagent.mcp.McpConnector;
import com.simplejavaagent.mcp.McpConnector.Connection;
import com.simplejavaagent.mcp.McpServer;
import com.simplejavaagent.mcp.McpServerRepository;
import com.simplejavaagent.model.ChatModels;
import com.simplejavaagent.model.ChatModels.AgentModel;
import com.simplejavaagent.tools.ToolRegistry;
import com.simplejavaagent.usage.UsageRepository;
import com.simplejavaagent.usage.UsageRepository.Purpose;
import com.simplejavaagent.web.NotFoundException;
import com.simplejavaagent.web.Picture;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.metadata.ChatResponseMetadata;
import org.springframework.ai.chat.metadata.DefaultUsage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.model.tool.ToolCallingChatOptions;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.definition.ToolDefinition;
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
        public ChatOptions getOptions() {
            return ToolCallingChatOptions.builder().build();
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

    private static final Picture PICTURE = new Picture("image/png", new byte[] {1});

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
            new ChatService(agents, conversations, knowledge, tools, mcpServers, mcp, models, usage);

    private final Account account = new Account(UUID.randomUUID(), "person", null, "", Account.Role.USER, 100L, true);
    private final Agent agent = new Agent(UUID.randomUUID(), "Helper", "", "Be kind.", true, null, null, null, null, null,
            List.of(), List.of(), null);
    private final Conversation conversation =
            new Conversation(UUID.randomUUID(), agent.id(), "Hi", OffsetDateTime.now());
    private final Turn turn = new Turn(account, agent, conversation, true, "Hi", List.of());
    private final List<ChatEvent> events = new ArrayList<>();

    @BeforeEach
    void setUp() {
        given(conversations.memory(conversation.id())).willReturn(new Memory("", List.of()));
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
        verify(conversations).addQuestion(conversation.id(), "Hi", List.of());
        verify(usage).add(account.id(), agent.id(), "fake", Purpose.ANSWER, 12, 3);
    }

    @Test
    void givesTheModelSummaryHistoryAndPassages() {
        given(conversations.memory(conversation.id())).willReturn(new Memory("They like tea.", List.of(
                new StoredMessage(2, Role.USER, "earlier question", null, List.of()),
                new StoredMessage(3, Role.ASSISTANT, "earlier answer", null, List.of()))));
        given(knowledge.search(agent.id(), "earlier question\nHi")).willReturn(List.of(new Passage("guide.pdf", "Say hello.", 0.8)));

        chat.answer(turn, events::add);

        List<Message> sent = model.prompt.getInstructions();
        assertThat(sent).extracting(Message::getText).element(0).asString()
                .startsWith("Be kind.").contains("They like tea.", "guide.pdf", "Say hello.");
        assertThat(sent.subList(1, sent.size())).extracting(Message::getText)
                .containsExactly("earlier question", "earlier answer", "Hi");
        assertThat(events).contains(new ChatEvent.Sources(List.of("guide.pdf")));
    }

    @Test
    void answersWithoutAnMcpServerThatIsDown() {
        McpServer server = server("Wiki");
        given(mcp.open(server)).willThrow(new IllegalStateException("refused"));

        chat.answer(turnWith(new McpChoice(server.id(), null)), events::add);

        assertThat(events).contains(new ChatEvent.Notice("The tools of Wiki are not available"), new ChatEvent.Done(7L));
    }

    @Test
    void givesTheModelOnlyTheChosenTools() {
        McpServer wiki = server("Wiki");
        McpServer office = server("Office");
        List<ToolCallback> wikiTools = List.of(tool("search"), tool("edit"));
        List<ToolCallback> officeTools = List.of(tool("search"), tool("door_code"));
        given(mcp.open(wiki)).willReturn(new Connection(mock(), wikiTools));
        given(mcp.open(office)).willReturn(new Connection(mock(), officeTools));
        given(mcpServers.findByAgent(any())).willReturn(List.of(wiki, office));

        chat.answer(turnWith(new McpChoice(wiki.id(), List.of("search")), new McpChoice(office.id(), null)), events::add);

        assertThat(((ToolCallingChatOptions) model.prompt.getOptions()).getToolCallbacks())
                .extracting(tool -> tool.getToolDefinition().name()).containsExactly("search", "door_code");
    }

    private McpServer server(String name) {
        McpServer server = new McpServer(UUID.randomUUID(), name, McpServer.Transport.SSE, "http://localhost:1/sse",
                null, null);
        given(mcpServers.findByAgent(any())).willReturn(List.of(server));
        return server;
    }

    private Turn turnWith(McpChoice... servers) {
        Agent changed = new Agent(agent.id(), "Helper", "", "Be kind.", true, null, null, null, null, null, List.of(),
                List.of(servers), null);
        given(models.of(changed)).willReturn(new AgentModel("Default", "fake", model));
        return new Turn(account, changed, conversation, false, "Hi", List.of());
    }

    private static ToolCallback tool(String name) {
        ToolCallback tool = mock();
        given(tool.getToolDefinition()).willReturn(
                ToolDefinition.builder().name(name).description(name).inputSchema("{}").build());
        return tool;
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

        assertThatThrownBy(() -> chat.begin(account, agent.id(), null, "Hi", List.of()))
                .isInstanceOf(ResponseStatusException.class);
        verify(conversations, never()).create(any(), any(), any());
    }

    @Test
    void refusesInactiveAgentsAndForeignConversations() {
        Agent inactive = new Agent(UUID.randomUUID(), "Off", "", "x", false, null, null, null, null, null,
                List.of(), List.of(), null);
        given(agents.find(inactive.id())).willReturn(Optional.of(inactive));

        assertThatThrownBy(() -> chat.begin(account, inactive.id(), null, "Hi", List.of())).isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> chat.begin(account, null, UUID.randomUUID(), "Hi", List.of()))
                .isInstanceOf(NotFoundException.class);
    }

    @Test
    void showsOnlyTheLatestPicturesAgain() {
        given(conversations.memory(conversation.id())).willReturn(new Memory("", List.of(
                new StoredMessage(1, Role.USER, "first", null, List.of(UUID.randomUUID())),
                new StoredMessage(2, Role.USER, "second", null, List.of(UUID.randomUUID())))));
        given(conversations.pictures(2)).willReturn(List.of(PICTURE));

        chat.answer(turn, events::add);
        assertThat(picturesPerQuestion()).containsExactly(0, 1, 0);

        chat.answer(new Turn(account, agent, conversation, false, "Hi", List.of(PICTURE, PICTURE)), events::add);
        assertThat(picturesPerQuestion()).containsExactly(0, 0, 2);
        verify(conversations, never()).pictures(1);
    }

    private List<Integer> picturesPerQuestion() {
        return model.prompt.getInstructions().stream().filter(UserMessage.class::isInstance)
                .map(message -> ((UserMessage) message).getMedia().size()).toList();
    }
}
