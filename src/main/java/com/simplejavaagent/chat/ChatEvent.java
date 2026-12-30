package com.simplejavaagent.chat;

import java.util.List;
import java.util.Locale;
import java.util.UUID;

/** What happens while an agent answers, in the order the browser receives it. */
sealed interface ChatEvent {

    /** Name of the server-sent event. */
    default String type() {
        return getClass().getSimpleName().toLowerCase(Locale.ROOT);
    }

    record Started(UUID conversationId, String title) implements ChatEvent {
    }

    /** Something the person should know, such as a tool server that is down. */
    record Notice(String text) implements ChatEvent {
    }

    /** Names of the documents given to the model. */
    record Sources(List<String> documents) implements ChatEvent {
    }

    /** The agent called a tool. */
    record Tool(String name) implements ChatEvent {
    }

    /** The next piece of the answer. */
    record Token(String text) implements ChatEvent {
    }

    /** @param messageId the stored answer, or null when the model said nothing */
    record Done(Long messageId) implements ChatEvent {
    }

    /** The model found a better title. Comes after {@link Done}, when the person can already go on. */
    record Titled(UUID conversationId, String title) implements ChatEvent {
    }

    record Failed(String message) implements ChatEvent {
    }
}
