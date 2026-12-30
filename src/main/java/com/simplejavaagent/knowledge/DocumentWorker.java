package com.simplejavaagent.knowledge;

import java.io.IOException;
import java.util.Optional;

import com.simplejavaagent.knowledge.DocumentReader.Text;
import com.simplejavaagent.knowledge.KnowledgeService.DocumentGoneException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Reads waiting documents one after the other in the background. A document waits until it is completely done, so
 * after a restart the work simply starts again.
 */
@Component
class DocumentWorker {

    private static final Logger log = LoggerFactory.getLogger(DocumentWorker.class);
    private static final int MAX_NAME = 200;

    private final DocumentRepository documents;
    private final DocumentReader reader;
    private final KnowledgeService knowledge;

    DocumentWorker(DocumentRepository documents, DocumentReader reader, KnowledgeService knowledge) {
        this.documents = documents;
        this.reader = reader;
        this.knowledge = knowledge;
    }

    @Scheduled(fixedDelayString = "${app.knowledge.check-every}")
    void readWaiting() {
        for (Optional<StoredDocument> next = documents.nextWaiting(); next.isPresent(); next = documents.nextWaiting()) {
            read(next.get());
        }
    }

    private void read(StoredDocument document) {
        try {
            Text text = reader.read(document);
            knowledge.replacePassages(document, text.passages());
            if (document.name().equals(document.address()) && !text.title().isEmpty()) {
                String title = text.title();
                documents.rename(document.id(), document.name(), title.substring(0, Math.min(title.length(), MAX_NAME)));
            }
        } catch (DocumentGoneException e) {
            log.debug("Document {} was deleted while it was being read", document.id());
        } catch (IOException e) {
            log.info("Cannot read document {}: {}", document.id(), e.toString());
            documents.markFailed(document.id(), e.getMessage());
        } catch (RuntimeException | Error e) { // One bad document must not hold up all others.
            log.error("Cannot index document {}", document.id(), e);
            documents.markFailed(document.id(), "The text could not be indexed. Check that the embedding model is running");
        }
    }
}
