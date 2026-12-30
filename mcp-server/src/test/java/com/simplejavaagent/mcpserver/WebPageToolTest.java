package com.simplejavaagent.mcpserver;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;

import com.simplejavaagent.mcpserver.PublicWeb.Page;
import org.junit.jupiter.api.Test;

class WebPageToolTest {

    @Test
    void readsTheMainTextOfAPage() throws IOException {
        String text = WebPageTool.text(page("text/html", """
                <html><head><title>News</title><style>p {}</style></head><body>
                <nav>Menu</nav><main><h1>Hello</h1><p>First   part.</p>

                <p>Second part.</p><script>track()</script><p hidden>Secret</p></main><footer>Imprint</footer>
                </body></html>"""));

        assertThat(text).startsWith("Title: News").contains("Hello", "First part.", "Second part.")
                .doesNotContain("Menu", "track", "Secret", "Imprint", "p {}");
    }

    @Test
    void shortensLongPages() throws IOException {
        assertThat(WebPageTool.text(page("text/plain", "x".repeat(20_000))))
                .hasSizeLessThan(8_100).endsWith("[The rest was left out.]");
    }

    @Test
    void refusesFilesThatAreNotText() {
        assertThatThrownBy(() -> WebPageTool.text(page("image/png", ""))).hasMessageContaining("not a text page");
    }

    private static Page page(String type, String content) {
        return new Page(URI.create("https://example.com/"), type, StandardCharsets.UTF_8,
                content.getBytes(StandardCharsets.UTF_8));
    }
}
