package com.simplejavaagent.knowledge;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;

import com.simplejavaagent.knowledge.PublicWeb.Page;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Element;
import org.springframework.ai.document.Document;
import org.springframework.ai.reader.ExtractedTextFormatter;
import org.springframework.ai.reader.tika.TikaDocumentReader;
import org.springframework.ai.transformer.splitter.TokenTextSplitter;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.stereotype.Component;

/** Gets the text out of documents. */
@Component
class DocumentReader {

    /** @param title of a web page, otherwise empty */
    record Text(String title, List<String> passages) {
    }

    private final DocumentRepository documents;
    private final PublicWeb web;
    private final int passageTokens;
    private final TokenTextSplitter splitter;

    DocumentReader(DocumentRepository documents, PublicWeb web,
            @Value("${app.knowledge.passage-tokens}") int passageTokens) {
        this.documents = documents;
        this.web = web;
        this.passageTokens = passageTokens;
        this.splitter = TokenTextSplitter.builder().withChunkSize(passageTokens).build();
    }

    /** @throws IOException with a message for the administrator */
    Text read(StoredDocument document) throws IOException {
        Text text = switch (document.source()) {
            case WEB_PAGE -> readPage(web.get(document.address()));
            case FILE -> new Text("", readFile(content(document)));
            case TEXT -> new Text("", split(new String(content(document), StandardCharsets.UTF_8)));
        };
        if (text.passages().isEmpty()) {
            throw new IOException("No text was found");
        }
        return text;
    }

    private Text readPage(Page page) throws IOException {
        if (!page.type().equals("text/html") && !page.type().equals("application/xhtml+xml")) {
            return new Text("", readFile(page.content())); // Such as a PDF file.
        }
        String charset = page.charset() == null ? null : page.charset().name(); // Null: ask the page itself.
        var html = Jsoup.parse(new ByteArrayInputStream(page.content()), charset, page.address().toString());
        html.select("script, style, noscript, template, nav, header, footer, aside, form, [hidden], "
                + "[aria-hidden=true]").remove();
        Element main = html.selectFirst("main, article, [role=main]");
        String text = (main == null ? html.body() : main).wholeText()
                .replaceAll("[ \\t\\x0B\\f\\r\\u00a0]+", " ").replaceAll(" ?\\n[ \\n]*", "\n");
        return new Text(html.title().strip(), split(text));
    }

    private byte[] content(StoredDocument document) throws IOException {
        return documents.content(document.id())
                .orElseThrow(() -> new IOException("The original is no longer here. Add the document again"));
    }

    private List<String> readFile(byte[] content) throws IOException {
        try {
            if (Workbook.isExcel(content)) {
                Workbook workbook = new Workbook();
                new TikaDocumentReader(new ByteArrayResource(content), workbook, ExtractedTextFormatter.defaults()).get();
                return workbook.passages(passageTokens, this::split);
            }
            StringBuilder text = new StringBuilder();
            new TikaDocumentReader(new ByteArrayResource(content)).get()
                    .forEach(part -> text.append(part.getText()).append('\n'));
            return split(text.toString());
        } catch (RuntimeException e) {
            throw new IOException("The file is damaged, protected or of an unknown kind", e);
        }
    }

    private List<String> split(String text) {
        String clean = text.replace("\0", "").strip(); // PostgreSQL cannot store the character 0.
        return clean.isEmpty() ? List.of() : splitter.apply(List.of(new Document(clean))).stream()
                .map(Document::getText).filter(part -> part != null && !part.isBlank()).toList();
    }
}
