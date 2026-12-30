package com.simplejavaagent.tools;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.ai.support.ToolCallbacks;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.stereotype.Component;

/** All tools an agent can be given. To add one, write a {@code @Tool} method and list its class here. */
@Component
public class ToolRegistry {

    private final Map<String, ToolCallback> tools = new LinkedHashMap<>();

    ToolRegistry(TimeTool time, CalculatorTool calculator, WeatherTool weather) {
        for (ToolCallback tool : ToolCallbacks.from(time, calculator, weather)) {
            tools.put(tool.getToolDefinition().name(), tool);
        }
    }

    public Map<String, String> descriptions() {
        Map<String, String> descriptions = new LinkedHashMap<>();
        tools.forEach((name, tool) -> descriptions.put(name, tool.getToolDefinition().description()));
        return descriptions;
    }

    public List<ToolCallback> find(Collection<String> names) {
        return names.stream().distinct().map(name -> {
            ToolCallback tool = tools.get(name);
            if (tool == null) {
                throw new IllegalArgumentException("Unknown tool: " + name);
            }
            return tool;
        }).toList();
    }
}
