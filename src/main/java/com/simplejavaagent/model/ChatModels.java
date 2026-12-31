package com.simplejavaagent.model;

import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import com.simplejavaagent.agent.Agent;
import io.micrometer.observation.ObservationRegistry;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.ollama.OllamaChatModel;
import org.springframework.ai.ollama.api.OllamaApi;
import org.springframework.ai.ollama.api.OllamaChatOptions;
import org.springframework.ai.openai.OpenAiChatModel;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** Connects agents to their models. */
@Component
public class ChatModels {

    public record AgentModel(String provider, String name, ChatModel chat) {
    }

    private record Settings(Provider provider, String model, Double temperature, Double topP, Integer maxTokens) {
    }

    /** Reasoning models can be silent for minutes before they answer. */
    private static final Duration OPENAI_TIMEOUT = Duration.ofMinutes(10);

    private final ProviderRepository providers;
    private final DefaultModel defaultModel;
    private final int ollamaContext;
    private final ObservationRegistry observations; // Counts requests and tokens for the monitoring.
    /** Clients keep connections open, so agents with the same settings share one. */
    private final Map<Settings, ChatModel> clients = new ConcurrentHashMap<>();

    ChatModels(ProviderRepository providers, DefaultModel defaultModel,
            @Value("${app.ollama-context-tokens}") int ollamaContext, ObservationRegistry observations) {
        this.providers = providers;
        this.defaultModel = defaultModel;
        this.ollamaContext = ollamaContext;
        this.observations = observations;
    }

    public AgentModel of(Agent agent) {
        Provider provider = agent.providerId() == null ? defaultModel.provider()
                : providers.find(agent.providerId()).orElseThrow(() -> new IllegalStateException("Provider not found"));
        String model = agent.model() == null ? defaultModel.model() : agent.model();
        Settings settings = new Settings(provider, model, agent.temperature(), agent.topP(), agent.maxTokens());
        return new AgentModel(provider.name(), model, clients.computeIfAbsent(settings, this::connect));
    }

    private ChatModel connect(Settings settings) {
        return switch (settings.provider().kind()) {
            case OLLAMA -> ollama(settings);
            case OPENAI, AZURE_OPENAI -> openAi(settings);
        };
    }

    private ChatModel ollama(Settings settings) {
        OllamaChatOptions options = OllamaChatOptions.builder()
                .model(settings.model())
                .temperature(settings.temperature())
                .topP(settings.topP())
                .numPredict(settings.maxTokens())
                .numCtx(ollamaContext)
                .disableThinking() // Small local models take minutes when they think first.
                .build();
        return OllamaChatModel.builder()
                .ollamaApi(OllamaApi.builder().baseUrl(settings.provider().baseUrl()).build())
                .options(options)
                .observationRegistry(observations)
                .build();
    }

    private ChatModel openAi(Settings settings) {
        OpenAiChatOptions.Builder options = OpenAiChatOptions.builder()
                .baseUrl(settings.provider().baseUrl())
                .apiKey(settings.provider().apiKey())
                .timeout(OPENAI_TIMEOUT)
                .model(settings.model())
                .temperature(settings.temperature())
                .topP(settings.topP())
                .maxCompletionTokens(settings.maxTokens());
        if (settings.provider().kind() == Provider.Kind.AZURE_OPENAI) {
            options.azure(true).deploymentName(settings.model());
        }
        return OpenAiChatModel.builder().options(options.build()).observationRegistry(observations).build();
    }
}
