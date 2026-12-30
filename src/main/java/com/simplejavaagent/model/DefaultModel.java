package com.simplejavaagent.model;

import com.simplejavaagent.model.Provider.Kind;
import org.springframework.boot.context.properties.ConfigurationProperties;

/** The model of agents that do not choose their own, from {@code app.default-model}. */
@ConfigurationProperties("app.default-model")
public record DefaultModel(Kind kind, String baseUrl, String apiKey, String model) {

    Provider provider() {
        return new Provider(null, "Default", kind, baseUrl, apiKey);
    }
}
