package com.simplejavaagent.knowledge;

import java.util.List;
import java.util.UUID;

import com.simplejavaagent.agent.AgentRepository;
import com.simplejavaagent.knowledge.KnowledgeService.StoredDocument;
import com.simplejavaagent.web.NotFoundException;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
class KnowledgeController {

    private final AgentRepository agents;
    private final KnowledgeService knowledge;

    KnowledgeController(AgentRepository agents, KnowledgeService knowledge) {
        this.agents = agents;
        this.knowledge = knowledge;
    }

    @GetMapping("/api/admin/agents/{agentId}/documents")
    List<StoredDocument> list(@PathVariable UUID agentId) {
        return knowledge.list(agentId);
    }

    @PostMapping("/api/admin/agents/{agentId}/documents")
    @ResponseStatus(HttpStatus.CREATED)
    StoredDocument add(@PathVariable UUID agentId, @RequestParam MultipartFile file) {
        agents.find(agentId).orElseThrow(() -> new NotFoundException("Agent not found"));
        String name = file.getOriginalFilename();
        return knowledge.add(agentId, name == null || name.isBlank() ? "Untitled" : name, file.getResource());
    }

    @DeleteMapping("/api/admin/documents/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(@PathVariable UUID id) {
        if (!knowledge.delete(id)) {
            throw new NotFoundException("Document not found");
        }
    }
}
