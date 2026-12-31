package com.simplejavaagent.knowledge;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.ai.vectorstore.filter.FilterExpressionBuilder;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * What agents can look up. Documents are split into passages, which are found again by meaning.
 * Passages live only in the table of the vector store.
 */
@Service
public class KnowledgeService {

    private static final String AGENT_ID = "agentId";
    private static final String DOCUMENT_ID = "documentId";
    private static final String POSITION = "position";
    /** Passages sent to the embedding model at once. Local models do one request at a time, and chats need it too. */
    private static final int BATCH = 4;
    /** Qwen models find more when a question, but not a passage, comes with this. */
    private static final String QWEN_INSTRUCTION =
            "Instruct: Given a web search query, retrieve relevant passages that answer the query\nQuery:";

    /** @param similarity to the question, from 0 to 1 */
    public record Passage(String document, String text, double similarity) {
    }

    record StoredPassage(UUID id, UUID documentId, int position, String text) {
    }

    private final DocumentRepository documents;
    private final JdbcClient jdbc;
    private final VectorStore vectors;
    private final String selectPassages;
    private final int maxPassages;
    private final double minSimilarity;
    private final String instruction;

    KnowledgeService(DocumentRepository documents, JdbcClient jdbc, VectorStore vectors,
            @Value("${spring.ai.vectorstore.pgvector.table-name}") String table,
            @Value("${app.knowledge.max-passages}") int maxPassages,
            @Value("${app.knowledge.min-similarity}") double minSimilarity,
            @Value("${spring.ai.ollama.embedding.model:}") String ollamaModel) {
        this.documents = documents;
        this.jdbc = jdbc;
        this.vectors = vectors;
        // Passages from before version 4 of the database have no position.
        this.selectPassages = """
                SELECT id, (metadata->>'documentId')::uuid AS document_id,
                    coalesce((metadata->>'position')::int, 0) AS position, content AS text
                FROM\s""" + table;
        this.maxPassages = maxPassages;
        this.minSimilarity = minSimilarity;
        this.instruction = ollamaModel.contains("qwen3-embedding") ? QWEN_INSTRUCTION : "";
    }

    /** Finds the passages of the agent's active documents that fit the question best. */
    public List<Passage> search(UUID agentId, String question) {
        Map<String, StoredDocument> active = documents.findByAgent(agentId).stream().filter(StoredDocument::active)
                .collect(Collectors.toMap(document -> document.id().toString(), Function.identity()));
        if (active.isEmpty()) {
            return List.of(); // Saves a call to the embedding model.
        }
        return vectors.similaritySearch(SearchRequest.builder()
                        .query(instruction + question)
                        .topK(maxPassages)
                        .similarityThreshold(minSimilarity)
                        .filterExpression(new FilterExpressionBuilder()
                                .in(DOCUMENT_ID, active.keySet().toArray()).build())
                        .build())
                .stream()
                .map(found -> new Passage(active.get((String) found.getMetadata().get(DOCUMENT_ID)).name(),
                        found.getText(), found.getScore() == null ? 0 : found.getScore()))
                .toList();
    }

    List<StoredPassage> passages(UUID documentId) {
        return jdbc.sql(selectPassages + " WHERE metadata->>'documentId' = :id ORDER BY position, id")
                .param("id", documentId.toString()).query(StoredPassage.class).list();
    }

    Optional<StoredPassage> passage(UUID id) {
        return jdbc.sql(selectPassages + " WHERE id = :id").param("id", id).query(StoredPassage.class).optional();
    }

    /** Saves what was read from a document, in place of what was there before. */
    @Transactional
    public void replacePassages(StoredDocument document, List<String> texts) {
        List<String> old = passages(document.id()).stream().map(passage -> passage.id().toString()).toList();
        for (int start = 0; start < texts.size(); start += BATCH) {
            if (documents.find(document.id()).isEmpty()) {
                throw new DocumentGoneException(); // Saves the rest of the work.
            }
            vectors.add(IntStream.range(start, Math.min(start + BATCH, texts.size()))
                    .mapToObj(position -> toVector(UUID.randomUUID(), document, position, texts.get(position)))
                    .toList());
        }
        if (!old.isEmpty()) {
            vectors.delete(old);
        }
        // Last, because it locks the row, and nobody should wait for the embedding model to delete a document.
        if (!documents.markReady(document.id())) {
            throw new DocumentGoneException(); // Takes back the passages.
        }
    }

    @Transactional
    public void addPassage(StoredDocument document, String text) {
        List<StoredPassage> passages = passages(document.id());
        int position = passages.isEmpty() ? 0 : passages.getLast().position() + 1;
        vectors.add(List.of(toVector(UUID.randomUUID(), document, position, text)));
    }

    /** Changes a passage; its vector is calculated again. */
    void changePassage(StoredDocument document, StoredPassage passage, String text) {
        vectors.add(List.of(toVector(passage.id(), document, passage.position(), text)));
    }

    void deletePassage(UUID id) {
        vectors.delete(List.of(id.toString()));
    }

    /** The document goes first: that waits for a reader that is about to save passages, so none stay behind. */
    @Transactional
    public boolean delete(UUID documentId) {
        boolean found = documents.delete(documentId);
        vectors.delete(new FilterExpressionBuilder().eq(DOCUMENT_ID, documentId.toString()).build());
        return found;
    }

    @Transactional
    public void deleteAll(UUID agentId) {
        documents.deleteByAgent(agentId);
        vectors.delete(new FilterExpressionBuilder().eq(AGENT_ID, agentId.toString()).build());
    }

    private static Document toVector(UUID id, StoredDocument document, int position, String text) {
        return new Document(id.toString(), text, Map.of(AGENT_ID, document.agentId().toString(),
                DOCUMENT_ID, document.id().toString(), POSITION, position));
    }

    /** The document was deleted while it was being read. */
    static final class DocumentGoneException extends RuntimeException {
    }
}
