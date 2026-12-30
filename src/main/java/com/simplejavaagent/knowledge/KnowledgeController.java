package com.simplejavaagent.knowledge;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;

import com.simplejavaagent.agent.AgentRepository;
import com.simplejavaagent.knowledge.KnowledgeService.Passage;
import com.simplejavaagent.knowledge.KnowledgeService.StoredPassage;
import com.simplejavaagent.knowledge.StoredDocument.Source;
import com.simplejavaagent.knowledge.StoredDocument.Status;
import com.simplejavaagent.web.NotFoundException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/** Added documents are read in the background; their status tells when they are ready. */
@RestController
@RequestMapping("/api/admin")
class KnowledgeController {

    record WebPageRequest(@NotBlank @Size(max = 2_000) String address) {
    }

    record TextRequest(@NotBlank @Size(max = 200) String name, @NotBlank @Size(max = 1_000_000) String text) {
    }

    record DocumentRequest(@NotBlank @Size(max = 200) String name, boolean active) {
    }

    /** The limit keeps passages within what embedding models can read. */
    record PassageRequest(@NotBlank @Size(max = 6_000) String text) {
    }

    private final AgentRepository agents;
    private final DocumentRepository documents;
    private final KnowledgeService knowledge;

    KnowledgeController(AgentRepository agents, DocumentRepository documents, KnowledgeService knowledge) {
        this.agents = agents;
        this.documents = documents;
        this.knowledge = knowledge;
    }

    @GetMapping("/agents/{agentId}/documents")
    List<StoredDocument> list(@PathVariable UUID agentId) {
        return documents.findByAgent(agentId);
    }

    @PostMapping("/agents/{agentId}/documents")
    @ResponseStatus(HttpStatus.CREATED)
    StoredDocument addFile(@PathVariable UUID agentId, @RequestParam MultipartFile file) throws IOException {
        requireAgent(agentId);
        String name = file.getOriginalFilename();
        return documents.add(agentId, name == null || name.isBlank() ? "Untitled" : name, Source.FILE, null,
                file.getBytes());
    }

    @PostMapping("/agents/{agentId}/documents/web-pages")
    @ResponseStatus(HttpStatus.CREATED)
    StoredDocument addWebPage(@PathVariable UUID agentId, @Valid @RequestBody WebPageRequest request) {
        requireAgent(agentId);
        String address = PublicWeb.parse(request.address()).toString();
        return documents.add(agentId, address, Source.WEB_PAGE, address, null); // Its title replaces the name.
    }

    @PostMapping("/agents/{agentId}/documents/texts")
    @ResponseStatus(HttpStatus.CREATED)
    StoredDocument addText(@PathVariable UUID agentId, @Valid @RequestBody TextRequest request) {
        requireAgent(agentId);
        return documents.add(agentId, request.name().strip(), Source.TEXT, null,
                request.text().getBytes(StandardCharsets.UTF_8));
    }

    /** Shows what the agent would find for a question. */
    @GetMapping("/agents/{agentId}/passages")
    List<Passage> search(@PathVariable UUID agentId, @RequestParam @NotBlank @Size(max = 1_000) String question) {
        return knowledge.search(agentId, question);
    }

    @PutMapping("/documents/{id}")
    StoredDocument update(@PathVariable UUID id, @Valid @RequestBody DocumentRequest request) {
        documents.update(id, request.name().strip(), request.active());
        return requireDocument(id);
    }

    /** Fetches a web page again, or gives a document that failed another try. */
    @PostMapping("/documents/{id}/read")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void readAgain(@PathVariable UUID id) {
        StoredDocument document = requireDocument(id);
        if (document.source() != Source.WEB_PAGE && document.status() != Status.FAILED) {
            throw new IllegalArgumentException("Only web pages can be read again. Add the file once more instead");
        }
        documents.readAgain(id);
    }

    @DeleteMapping("/documents/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(@PathVariable UUID id) {
        if (!knowledge.delete(id)) {
            throw new NotFoundException("Document not found");
        }
    }

    @GetMapping("/documents/{id}/passages")
    List<StoredPassage> passages(@PathVariable UUID id) {
        requireDocument(id);
        return knowledge.passages(id);
    }

    @PostMapping("/documents/{id}/passages")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void addPassage(@PathVariable UUID id, @Valid @RequestBody PassageRequest request) {
        knowledge.addPassage(requireSettled(id), request.text().strip());
    }

    @PutMapping("/passages/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void changePassage(@PathVariable UUID id, @Valid @RequestBody PassageRequest request) {
        StoredPassage passage = requirePassage(id);
        knowledge.changePassage(requireSettled(passage.documentId()), passage, request.text().strip());
    }

    @DeleteMapping("/passages/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void deletePassage(@PathVariable UUID id) {
        requireSettled(requirePassage(id).documentId());
        knowledge.deletePassage(id);
    }

    private void requireAgent(UUID id) {
        agents.find(id).orElseThrow(() -> new NotFoundException("Agent not found"));
    }

    private StoredDocument requireDocument(UUID id) {
        return documents.find(id).orElseThrow(() -> new NotFoundException("Document not found"));
    }

    /** Changes to a document that is about to be read would be lost. */
    private StoredDocument requireSettled(UUID id) {
        StoredDocument document = requireDocument(id);
        if (document.status() == Status.WAITING) {
            throw new IllegalArgumentException("This document is still being read. Try again when it is ready");
        }
        return document;
    }

    private StoredPassage requirePassage(UUID id) {
        return knowledge.passage(id).orElseThrow(() -> new NotFoundException("Passage not found"));
    }
}
