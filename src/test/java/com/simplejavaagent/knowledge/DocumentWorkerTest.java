package com.simplejavaagent.knowledge;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import java.io.IOException;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.simplejavaagent.knowledge.DocumentReader.Text;
import com.simplejavaagent.knowledge.KnowledgeService.DocumentGoneException;
import com.simplejavaagent.knowledge.StoredDocument.Source;
import com.simplejavaagent.knowledge.StoredDocument.Status;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class DocumentWorkerTest {

    private static final String ADDRESS = "https://example.com/";

    private final DocumentRepository documents = mock();
    private final DocumentReader reader = mock();
    private final KnowledgeService knowledge = mock();
    private final DocumentWorker worker = new DocumentWorker(documents, reader, knowledge);
    private final StoredDocument first = webPage(ADDRESS);
    private final StoredDocument second = webPage("My name");

    @BeforeEach
    void setUp() throws IOException {
        given(documents.nextWaiting()).willReturn(Optional.of(first), Optional.of(second), Optional.empty());
        given(reader.read(any())).willReturn(new Text("Title", List.of("text")));
    }

    @Test
    void readsAllWaitingDocuments() {
        worker.readWaiting();

        verify(knowledge).replacePassages(first, List.of("text"));
        verify(knowledge).replacePassages(second, List.of("text"));
        verify(documents).rename(first.id(), ADDRESS, "Title");
        verify(documents, never()).rename(second.id(), "My name", "Title");
    }

    @Test
    void goesOnAfterAFailure() throws IOException {
        given(reader.read(first)).willThrow(new IOException("The site answered with status 404"));
        willThrow(new IllegalStateException("down")).given(knowledge).replacePassages(second, List.of("text"));

        worker.readWaiting();

        verify(documents).markFailed(first.id(), "The site answered with status 404");
        verify(documents).markFailed(any(), contains("embedding model"));
    }

    @Test
    void forgetsDeletedDocuments() {
        willThrow(new DocumentGoneException()).given(knowledge).replacePassages(first, List.of("text"));

        worker.readWaiting();

        verify(documents, never()).markFailed(any(), any());
    }

    private static StoredDocument webPage(String name) {
        return new StoredDocument(UUID.randomUUID(), UUID.randomUUID(), name, Source.WEB_PAGE, ADDRESS, true,
                Status.WAITING, null, OffsetDateTime.now());
    }
}
