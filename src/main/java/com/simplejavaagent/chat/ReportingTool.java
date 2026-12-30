package com.simplejavaagent.chat;

import java.util.function.Consumer;

import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.definition.ToolDefinition;
import org.springframework.ai.tool.metadata.ToolMetadata;

/** Reports each call of a tool, so that people can see what the agent does. */
record ReportingTool(ToolCallback tool, Consumer<String> onCall) implements ToolCallback {

    @Override
    public ToolDefinition getToolDefinition() {
        return tool.getToolDefinition();
    }

    @Override
    public ToolMetadata getToolMetadata() {
        return tool.getToolMetadata();
    }

    @Override
    public String call(String input) {
        onCall.accept(getToolDefinition().name());
        return tool.call(input);
    }

    @Override
    public String call(String input, ToolContext context) {
        onCall.accept(getToolDefinition().name());
        return tool.call(input, context);
    }
}
