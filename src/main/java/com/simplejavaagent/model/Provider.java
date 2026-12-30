package com.simplejavaagent.model;

import java.util.UUID;

/** A service that runs chat models. The default one comes from the configuration and has no id. */
public record Provider(UUID id, String name, Kind kind, String baseUrl, String apiKey) {

    public enum Kind {
        OLLAMA,
        /** OpenAI, or any service with the same API. */
        OPENAI,
        AZURE_OPENAI
    }

    @Override
    public String toString() {
        return "Provider[" + name + ", " + kind + ", " + baseUrl + "]"; // Keeps the key out of logs.
    }
}
