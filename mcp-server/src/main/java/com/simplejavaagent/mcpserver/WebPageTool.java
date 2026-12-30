package com.simplejavaagent.mcpserver;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

import com.simplejavaagent.mcpserver.PublicWeb.Page;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;

class WebPageTool {

    private static final Logger log = LoggerFactory.getLogger(WebPageTool.class);
    /** Small local models have little room; this is about 2000 tokens. */
    private static final int MAX_TEXT = 8_000;

    private final PublicWeb web;

    WebPageTool(PublicWeb web) {
        this.web = web;
    }

    @Tool(name = "read_web_page", description = "Read the text of a public web page. Use it when you have an address.")
    String read(@ToolParam(description = "Full address, for example https://example.com/news") String address) {
        try {
            return text(web.get(address));
        } catch (IOException e) {
            log.info("Cannot read a web page: {}", e.toString());
            return "Cannot read this page: " + e.getMessage();
        }
    }

    static String text(Page page) throws IOException {
        return switch (page.type()) {
            case "text/html", "application/xhtml+xml" -> {
                String charset = page.charset() == null ? null : page.charset().name(); // Null: ask the page itself.
                yield html(Jsoup.parse(new ByteArrayInputStream(page.content()), charset, page.address().toString()));
            }
            case "text/plain", "text/markdown", "text/csv", "application/json" ->
                shorten(new String(page.content(), page.charset() == null ? StandardCharsets.UTF_8 : page.charset()));
            default -> throw new IOException("it is not a text page (" + page.type() + ")");
        };
    }

    private static String html(Document document) {
        document.select("script, style, noscript, template, nav, header, footer, aside, form, [hidden], "
                + "[aria-hidden=true]").remove();
        Element main = document.selectFirst("main, article, [role=main]");
        String text = (main == null ? document.body() : main).wholeText()
                .replaceAll("[ \\t\\x0B\\f\\r\\u00a0]+", " ").replaceAll(" ?\\n[ \\n]*", "\n").strip();
        return shorten("Title: " + document.title() + "\n\n" + (text.isEmpty() ? "(The page has no text.)" : text));
    }

    private static String shorten(String text) {
        return text.length() <= MAX_TEXT ? text : text.substring(0, MAX_TEXT) + "\n[The rest was left out.]";
    }
}
