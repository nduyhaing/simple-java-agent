package com.simplejavaagent.knowledge;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.verify;

import java.util.List;
import java.util.stream.IntStream;

import com.simplejavaagent.DatabaseTest;
import com.simplejavaagent.knowledge.KnowledgeService.DocumentGoneException;
import com.simplejavaagent.knowledge.KnowledgeService.Passage;
import com.simplejavaagent.knowledge.KnowledgeService.StoredPassage;
import com.simplejavaagent.knowledge.StoredDocument.Source;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class KnowledgeDatabaseTest extends DatabaseTest {

    @Autowired
    private DocumentRepository documents;

    @Autowired
    private KnowledgeService knowledge;

    @Test
    void findsPassagesOfActiveDocuments() {
        StoredDocument animals = add("Animals");
        StoredDocument plants = add("Plants");
        assertThat(documents.nextWaiting()).contains(animals);
        assertThat(documents.content(animals.id())).isPresent();

        knowledge.replacePassages(animals, List.of("cats sleep", "dogs bark"));
        knowledge.replacePassages(plants, List.of("clover is green"));

        assertThat(documents.nextWaiting()).isEmpty();
        assertThat(documents.content(animals.id())).isEmpty();
        assertThat(knowledge.search(assistant(), "c?")).extracting(Passage::text)
                .containsExactlyInAnyOrder("cats sleep", "clover is green");
        verify(embedding).embed(startsWith("Instruct: ")); // The default model is from Qwen.
        documents.update(plants.id(), "Plants", false);
        assertThat(knowledge.search(assistant(), "c?")).extracting(Passage::document).containsExactly("Animals");
    }

    @Test
    void keepsPassagesInOrderAndDeletesThemWithTheirDocument() {
        StoredDocument document = add("Numbers");
        List<String> texts = IntStream.range(0, 10).mapToObj(number -> "number " + number).toList();
        knowledge.replacePassages(document, List.of("old"));
        knowledge.replacePassages(document, texts);
        knowledge.addPassage(document, "last");

        List<StoredPassage> passages = knowledge.passages(document.id());
        assertThat(passages).extracting(StoredPassage::text).startsWith("number 0", "number 1").endsWith("number 9", "last")
                .hasSize(11);
        knowledge.changePassage(document, passages.getFirst(), "zero");
        knowledge.deletePassage(passages.get(1).id());
        assertThat(knowledge.passages(document.id())).extracting(StoredPassage::text).startsWith("zero", "number 2");

        assertThat(knowledge.delete(document.id())).isTrue();
        assertThat(knowledge.passages(document.id())).isEmpty();
        assertThatThrownBy(() -> knowledge.replacePassages(document, texts)).isInstanceOf(DocumentGoneException.class);
        assertThat(knowledge.passages(document.id())).isEmpty();
    }

    private StoredDocument add(String name) {
        return documents.add(assistant(), name, Source.TEXT, null, name.getBytes());
    }
}
