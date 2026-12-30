package com.simplejavaagent.mcpserver;

import java.util.ArrayList;
import java.util.List;

import org.springframework.ai.tool.ToolCallbackProvider;
import org.springframework.ai.tool.method.MethodToolCallbackProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.web.client.RestClient;

@SpringBootApplication
public class McpServerApplication {

    public static void main(String[] args) {
        SpringApplication.run(McpServerApplication.class, args);
    }

    /** The tools this server offers. To add one, write a {@code @Tool} method and list its object here. */
    @Bean
    ToolCallbackProvider tools(PublicWeb web, RestClient.Builder http,
            @Value("${tools.brave-api-key}") String braveApiKey) {
        RestClient client = http.requestFactory(web.requestFactory()).build();
        List<Object> tools = new ArrayList<>(List.of(new WebPageTool(web), new WikipediaTool(client)));
        if (!braveApiKey.isBlank()) {
            tools.add(new WebSearchTool(client, braveApiKey));
        }
        return MethodToolCallbackProvider.builder().toolObjects(tools.toArray()).build();
    }
}
