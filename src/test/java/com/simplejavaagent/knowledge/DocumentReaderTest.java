package com.simplejavaagent.knowledge;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import com.simplejavaagent.knowledge.DocumentReader.Text;
import com.simplejavaagent.knowledge.PublicWeb.Page;
import com.simplejavaagent.knowledge.StoredDocument.Source;
import com.simplejavaagent.knowledge.StoredDocument.Status;
import org.junit.jupiter.api.Test;

class DocumentReaderTest {

    private final DocumentRepository documents = mock();
    private final PublicWeb web = mock();
    private final DocumentReader reader = new DocumentReader(documents, web, 400);

    @Test
    void readsTheMainTextOfAWebPage() throws IOException {
        StoredDocument document = document(Source.WEB_PAGE);
        given(web.get(document.address())).willReturn(page("text/html", """
                <html><head><title>Opening hours</title></head><body><nav>Menu</nav>
                <main><h1>Shop</h1><p>Open from nine to five.</p><script>track()</script></main>
                <footer>Imprint</footer></body></html>"""));

        Text text = reader.read(document);

        assertThat(text.title()).isEqualTo("Opening hours");
        assertThat(String.join("\n", text.passages())).contains("Shop", "nine to five")
                .doesNotContain("Menu", "track", "Imprint");
    }

    @Test
    void readsWordFiles() throws IOException {
        assertThat(read(Source.FILE, wordFile("Every employee gets 27 days."))).singleElement()
                .asString().contains("Every employee gets 27 days.");
    }

    @Test
    void readsTextWithoutCharactersTheDatabaseRefuses() throws IOException {
        assertThat(read(Source.TEXT, bytes("Xin chào\0 <b>Huế</b>"))).containsExactly("Xin chào <b>Huế</b>");
    }

    @Test
    void splitsLongTexts() throws IOException {
        assertThat(read(Source.TEXT, bytes("The shop opens at nine. ".repeat(400)))).hasSizeGreaterThan(3);
    }

    @Test
    void explainsWhyADocumentCannotBeRead() {
        assertThatThrownBy(() -> read(Source.TEXT, bytes(" \n"))).isInstanceOf(IOException.class)
                .hasMessage("No text was found");
        assertThatThrownBy(() -> read(Source.FILE, bytes("%PDF-1.7 broken"))).isInstanceOf(IOException.class);
        assertThatThrownBy(() -> reader.read(document(Source.FILE))).hasMessageContaining("Add the document again");
    }

    private List<String> read(Source source, byte[] content) throws IOException {
        StoredDocument document = document(source);
        given(documents.content(document.id())).willReturn(Optional.of(content));
        return reader.read(document).passages();
    }

    private static StoredDocument document(Source source) {
        return new StoredDocument(UUID.randomUUID(), UUID.randomUUID(), "Name", source, "https://example.com/", true,
                Status.WAITING, null, OffsetDateTime.now());
    }

    private static Page page(String type, String content) {
        return new Page(URI.create("https://example.com/"), type, StandardCharsets.UTF_8, bytes(content));
    }

    private static byte[] bytes(String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }

    /** The smallest file that counts as a Word document. */
    private static byte[] wordFile(String text) throws IOException {
        var file = new ByteArrayOutputStream();
        try (var zip = new ZipOutputStream(file)) {
            add(zip, "[Content_Types].xml", """
                    <Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
                    <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
                    <Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/>
                    </Types>""");
            add(zip, "_rels/.rels", """
                    <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
                    <Relationship Id="r1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="word/document.xml"/>
                    </Relationships>""");
            add(zip, "word/document.xml", """
                    <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
                    <w:body><w:p><w:r><w:t>%s</w:t></w:r></w:p></w:body></w:document>""".formatted(text));
        }
        return file.toByteArray();
    }

    private static void add(ZipOutputStream zip, String name, String content) throws IOException {
        zip.putNextEntry(new ZipEntry(name));
        zip.write(bytes("<?xml version=\"1.0\" encoding=\"UTF-8\"?>" + content));
    }
}
