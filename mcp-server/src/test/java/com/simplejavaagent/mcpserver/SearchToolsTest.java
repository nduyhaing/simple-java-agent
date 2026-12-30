package com.simplejavaagent.mcpserver;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import org.hamcrest.Matchers;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class SearchToolsTest {

    private final RestClient.Builder builder = RestClient.builder();
    private final MockRestServiceServer service = MockRestServiceServer.bindTo(builder).build();
    private final WikipediaTool wikipedia = new WikipediaTool(builder.build());
    private final WebSearchTool web = new WebSearchTool(builder.build(), "test-key");

    @Test
    void searchesWikipedia() {
        service.expect(requestTo(Matchers.allOf(Matchers.startsWith("https://de.wikipedia.org/w/api.php?"),
                Matchers.endsWith("srsearch=A%26B")))).andRespond(withSuccess("""
                {"batchcomplete": "", "query": {"search": [
                  {"ns": 0, "title": "Z\u00fcrich See", "snippet": "The <span class=\\"searchmatch\\">lake</span> &amp; city"}]}}
                """, MediaType.APPLICATION_JSON));

        assertThat(wikipedia.search("A&B", "DE"))
                .isEqualTo("Zürich See\nThe lake & city\nhttps://de.wikipedia.org/wiki/Z%C3%BCrich_See");
    }

    @Test
    void refusesLanguagesThatWouldChangeTheAddress() {
        assertThat(wikipedia.search("x", "evil.example/")).startsWith("Unknown language");
        service.verify();
    }

    @Test
    void searchesTheWeb() {
        service.expect(requestTo("https://api.search.brave.com/res/v1/web/search?count=5&q=java%2025"))
                .andExpect(header("X-Subscription-Token", "test-key"))
                .andRespond(withSuccess("""
                        {"web": {"results": [{"title": "Java", "url": "https://example.com/", "description": "<strong>New</strong> release"}]}}
                        """, MediaType.APPLICATION_JSON));

        assertThat(web.search("java 25")).isEqualTo("Java\nhttps://example.com/\nNew release");
    }

    @Test
    void saysWhenASearchFails() {
        service.expect(requestTo(Matchers.anything())).andRespond(withServerError());

        assertThat(web.search("java")).contains("not available");
    }
}
