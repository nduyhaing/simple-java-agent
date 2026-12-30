package com.simplejavaagent.mcpserver;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;

import org.jsoup.Jsoup;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

class WikipediaTool {

    private static final Logger log = LoggerFactory.getLogger(WikipediaTool.class);

    record Answer(Query query) {
    }

    record Query(List<Article> search) {
    }

    /** @param snippet HTML with the found words marked */
    record Article(String title, String snippet) {
    }

    private final RestClient http;

    WikipediaTool(RestClient http) {
        this.http = http;
    }

    @Tool(name = "search_wikipedia", description = "Search Wikipedia for facts about people, places, history, science "
            + "and other topics. Returns short extracts and the address of each article.")
    String search(
            @ToolParam(description = "What to look for, in the language of the chosen Wikipedia") String query,
            @ToolParam(required = false, description = "Language code such as en, de or vi. Default: en") String language) {
        String chosen = language == null || language.isBlank() ? "en" : language.strip().toLowerCase(Locale.ROOT);
        if (!chosen.matches("[a-z]{2,3}")) {
            return "Unknown language. Use a code such as en, de or vi.";
        }
        String site = "https://" + chosen + ".wikipedia.org";
        try {
            Answer answer = http.get()
                    .uri(site + "/w/api.php?action=query&list=search&format=json&srlimit=5&srsearch={query}", query)
                    .retrieve().body(Answer.class);
            if (answer == null || answer.query() == null || answer.query().search().isEmpty()) {
                return "Wikipedia has no article about this";
            }
            return answer.query().search().stream()
                    .map(article -> "%s\n%s\n%s".formatted(article.title(), Jsoup.parse(article.snippet()).text(),
                            site + "/wiki/" + URLEncoder.encode(article.title().replace(' ', '_'), StandardCharsets.UTF_8)))
                    .collect(Collectors.joining("\n\n"));
        } catch (RestClientException e) {
            log.warn("Wikipedia failed", e);
            return "Wikipedia is not available right now";
        }
    }
}
