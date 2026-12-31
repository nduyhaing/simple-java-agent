package com.simplejavaagent.chat;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.simplejavaagent.account.Account;
import com.simplejavaagent.chat.ConversationRepository.Conversation;
import com.simplejavaagent.chat.ConversationRepository.Reaction;
import com.simplejavaagent.chat.ConversationRepository.StoredMessage;
import com.simplejavaagent.chat.ShareRepository.Share;
import com.simplejavaagent.chat.ShareRepository.SharedConversation;
import com.simplejavaagent.web.NotFoundException;
import com.simplejavaagent.web.Picture;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
class ConversationController {

    record RenameRequest(@NotBlank @Size(max = 200) String title) {
    }

    record ReactionRequest(Reaction reaction) {
    }

    record ShareRequest(@Min(1) @Max(365) int days) {
    }

    private final ConversationRepository conversations;
    private final ShareRepository shares;

    ConversationController(ConversationRepository conversations, ShareRepository shares) {
        this.conversations = conversations;
        this.shares = shares;
    }

    @GetMapping("/conversations")
    List<Conversation> list(@AuthenticationPrincipal Account me) {
        return conversations.findAll(me.id());
    }

    @GetMapping("/conversations/{id}/messages")
    List<StoredMessage> messages(@PathVariable UUID id, @AuthenticationPrincipal Account me) {
        requireOwn(id, me);
        return conversations.messages(id);
    }

    @PutMapping("/conversations/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void rename(@PathVariable UUID id, @Valid @RequestBody RenameRequest request,
            @AuthenticationPrincipal Account me) {
        if (!conversations.rename(id, me.id(), request.title().strip())) {
            throw new NotFoundException("Conversation not found");
        }
    }

    @DeleteMapping("/conversations/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(@PathVariable UUID id, @AuthenticationPrincipal Account me) {
        if (!conversations.delete(id, me.id())) {
            throw new NotFoundException("Conversation not found");
        }
    }

    @PutMapping("/messages/{id}/reaction")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void react(@PathVariable long id, @RequestBody ReactionRequest request, @AuthenticationPrincipal Account me) {
        if (!conversations.react(id, me.id(), request.reaction())) {
            throw new NotFoundException("Answer not found");
        }
    }

    @PostMapping("/conversations/{id}/share")
    @ResponseStatus(HttpStatus.CREATED)
    Share share(@PathVariable UUID id, @Valid @RequestBody ShareRequest request, @AuthenticationPrincipal Account me) {
        requireOwn(id, me);
        return shares.create(id, request.days())
                .orElseThrow(() -> new IllegalArgumentException("There is nothing to share yet"));
    }

    /** Withdraws all links to the conversation. */
    @DeleteMapping("/conversations/{id}/share")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void unshare(@PathVariable UUID id, @AuthenticationPrincipal Account me) {
        requireOwn(id, me);
        shares.deleteAll(id);
    }

    /** Open to everyone who has the link. */
    @GetMapping("/shared/{token}")
    SharedConversation shared(@PathVariable String token) {
        return shares.open(token).orElseThrow(() -> new NotFoundException("This link has expired or was withdrawn"));
    }

    @GetMapping("/pictures/{id}")
    ResponseEntity<byte[]> picture(@PathVariable UUID id, @AuthenticationPrincipal Account me) {
        return show(conversations.picture(id, me.id()));
    }

    @GetMapping("/shared/{token}/pictures/{id}")
    ResponseEntity<byte[]> sharedPicture(@PathVariable String token, @PathVariable UUID id) {
        return show(shares.picture(token, id));
    }

    private static ResponseEntity<byte[]> show(Optional<Picture> found) {
        Picture picture = found.orElseThrow(() -> new NotFoundException("Picture not found"));
        return ResponseEntity.ok().contentType(MediaType.parseMediaType(picture.type())).body(picture.data());
    }

    private void requireOwn(UUID id, Account me) {
        conversations.find(id, me.id()).orElseThrow(() -> new NotFoundException("Conversation not found"));
    }
}
