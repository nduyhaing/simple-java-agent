package com.simplejavaagent.tools;

import java.time.DateTimeException;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

@Component
class TimeTool {

    private static final DateTimeFormatter FORMAT =
            DateTimeFormatter.ofPattern("EEEE, d MMMM yyyy, HH:mm:ss 'UTC'xxx", Locale.ENGLISH);

    @Tool(name = "current_time", description = "Get the current date and time in a time zone.")
    String currentTime(@ToolParam(description = "IANA time zone, for example Asia/Ho_Chi_Minh or UTC") String timeZone) {
        try {
            return ZonedDateTime.now(ZoneId.of(timeZone)).format(FORMAT);
        } catch (DateTimeException e) {
            return "Unknown time zone. Use an IANA name such as Europe/Zurich.";
        }
    }
}
