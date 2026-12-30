package com.simplejavaagent.chat;

import java.io.IOException;
import java.util.UUID;

import com.simplejavaagent.account.Account;
import com.simplejavaagent.chat.ChatService.Turn;
import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

@RestController
class ChatController {

    private static final Logger log = LoggerFactory.getLogger(ChatController.class);

    /** Give {@code agentId} to start a conversation, or {@code conversationId} to continue one. */
    record ChatRequest(UUID agentId, UUID conversationId, @NotBlank @Size(max = 20_000) String message) {

        @AssertTrue(message = "agentId or conversationId is required")
        boolean isTargetGiven() {
            return agentId != null || conversationId != null;
        }
    }

    private static final class BrowserGoneException extends RuntimeException {

        BrowserGoneException(Exception cause) {
            super(cause);
        }
    }

    private final ChatService chat;

    ChatController(ChatService chat) {
        this.chat = chat;
    }

    /** Streams the answer as server-sent events; see {@link ChatEvent}. */
    @PostMapping("/api/chat")
    SseEmitter chat(@Valid @RequestBody ChatRequest request, @AuthenticationPrincipal Account me) {
        Turn turn = chat.begin(me, request.agentId(), request.conversationId(), request.message().strip());
        SseEmitter emitter = new SseEmitter(0L); // No time limit: local models can be slow.
        Thread.ofVirtual().name("chat-" + turn.conversation().id()).start(() -> run(turn, emitter));
        return emitter;
    }

    private void run(Turn turn, SseEmitter emitter) {
        try {
            chat.answer(turn, event -> send(emitter, event));
        } catch (BrowserGoneException e) {
            log.debug("The browser stopped conversation {}", turn.conversation().id());
        } catch (Exception e) {
            log.error("Conversation {} failed", turn.conversation().id(), e);
            try {
                send(emitter, new ChatEvent.Failed("The agent could not answer. Check that its model is running."));
            } catch (BrowserGoneException gone) {
                log.debug("Nobody is there to see the error");
            }
        }
        emitter.complete();
    }

    private static void send(SseEmitter emitter, ChatEvent event) {
        try {
            emitter.send(SseEmitter.event().name(event.type()).data(event, MediaType.APPLICATION_JSON));
        } catch (IOException | IllegalStateException e) {
            throw new BrowserGoneException(e);
        }
    }
}
