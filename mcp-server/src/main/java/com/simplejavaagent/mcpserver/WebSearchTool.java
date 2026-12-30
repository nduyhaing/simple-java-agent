package com.simplejavaagent.mcpserver;

import java.util.List;
import java.util.stream.Collectors;

import org.jsoup.Jsoup;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/** Searches with the <a href="https://brave.com/search/api/">Brave Search API</a>, which needs a key. */
class WebSearchTool {

    private static final Logger log = LoggerFactory.getLogger(WebSearchTool.class);

    record Answer(Web web) {
    }

    record Web(List<Result> results) {
    }

    /** @param description may contain HTML that marks the found words */
    record Result(String title, String url, String description) {
    }

    private final RestClient http;
    private final String apiKey;

    WebSearchTool(RestClient http, String apiKey) {
        this.http = http;
        this.apiKey = apiKey;
    }

    @Tool(name = "web_search", description = "Search the web for current information such as news, prices and events. "
            + "Returns titles, addresses and short descriptions.")
    String search(@ToolParam(description = "What to look for") String query) {
        try {
            Answer answer = http.get()
                    .uri("https://api.search.brave.com/res/v1/web/search?count=5&q={query}", query)
                    .header("X-Subscription-Token", apiKey)
                    .retrieve().body(Answer.class);
            if (answer == null || answer.web() == null || answer.web().results().isEmpty()) {
                return "Nothing found";
            }
            return answer.web().results().stream()
                    .map(result -> "%s\n%s\n%s".formatted(plain(result.title()), result.url(), plain(result.description())))
                    .collect(Collectors.joining("\n\n"));
        } catch (RestClientException e) {
            log.warn("The web search failed", e);
            return "The web search is not available right now";
        }
    }

    private static String plain(String html) {
        return html == null ? "" : Jsoup.parse(html).text();
    }
}
