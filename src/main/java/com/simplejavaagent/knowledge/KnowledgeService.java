package com.simplejavaagent.knowledge;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.ai.document.Document;
import org.springframework.ai.reader.tika.TikaDocumentReader;
import org.springframework.ai.transformer.splitter.TokenTextSplitter;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.ai.vectorstore.filter.FilterExpressionBuilder;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Documents an agent can draw on. Their text is split into passages, which are found again by meaning. */
@Service
public class KnowledgeService {

    static final String AGENT_ID = "agentId";
    static final String DOCUMENT_ID = "documentId";
    static final String NAME = "name";

    public record StoredDocument(UUID id, String name, OffsetDateTime createdAt) {
    }

    public record Passage(String document, String text) {
    }

    private final JdbcClient jdbc;
    private final VectorStore vectors;
    private final int maxPassages;
    private final double minSimilarity;
    private final TokenTextSplitter splitter;

    KnowledgeService(JdbcClient jdbc, VectorStore vectors,
            @Value("${app.knowledge.passage-tokens}") int passageTokens,
            @Value("${app.knowledge.max-passages}") int maxPassages,
            @Value("${app.knowledge.min-similarity}") double minSimilarity) {
        this.jdbc = jdbc;
        this.vectors = vectors;
        this.maxPassages = maxPassages;
        this.minSimilarity = minSimilarity;
        this.splitter = TokenTextSplitter.builder().withChunkSize(passageTokens).build();
    }

    public List<StoredDocument> list(UUID agentId) {
        return jdbc.sql("SELECT id, name, created_at FROM document WHERE agent_id = :agentId ORDER BY created_at, id")
                .param("agentId", agentId).query(StoredDocument.class).list();
    }

    @Transactional
    public StoredDocument add(UUID agentId, String name, Resource content) {
        List<Document> pages;
        try {
            pages = new TikaDocumentReader(content).get();
        } catch (RuntimeException e) {
            throw new IllegalArgumentException("Cannot read " + name, e);
        }
        UUID id = UUID.randomUUID();
        Map<String, Object> metadata = Map.of(AGENT_ID, agentId.toString(), DOCUMENT_ID, id.toString(), NAME, name);
        List<Document> passages = splitter.apply(pages).stream()
                .filter(page -> page.getText() != null && !page.getText().isBlank())
                .map(page -> new Document(page.getText(), metadata))
                .toList();
        if (passages.isEmpty()) {
            throw new IllegalArgumentException("No text found in " + name);
        }

        StoredDocument document = jdbc.sql("""
                INSERT INTO document (id, agent_id, name) VALUES (:id, :agentId, :name)
                RETURNING id, name, created_at
                """)
                .param("id", id).param("agentId", agentId).param("name", name)
                .query(StoredDocument.class).single();
        vectors.add(passages);
        return document;
    }

    @Transactional
    public boolean delete(UUID documentId) {
        vectors.delete(new FilterExpressionBuilder().eq(DOCUMENT_ID, documentId.toString()).build());
        return jdbc.sql("DELETE FROM document WHERE id = :id").param("id", documentId).update() > 0;
    }

    @Transactional
    public void deleteAll(UUID agentId) {
        vectors.delete(new FilterExpressionBuilder().eq(AGENT_ID, agentId.toString()).build());
        jdbc.sql("DELETE FROM document WHERE agent_id = :agentId").param("agentId", agentId).update();
    }

    public List<Passage> search(UUID agentId, String question) {
        if (list(agentId).isEmpty()) {
            return List.of(); // Saves a call to the embedding model.
        }
        return vectors.similaritySearch(SearchRequest.builder()
                        .query(question)
                        .topK(maxPassages)
                        .similarityThreshold(minSimilarity)
                        .filterExpression(new FilterExpressionBuilder().eq(AGENT_ID, agentId.toString()).build())
                        .build())
                .stream()
                .map(found -> new Passage((String) found.getMetadata().get(NAME), found.getText()))
                .toList();
    }
}
