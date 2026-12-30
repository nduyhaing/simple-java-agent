package com.simplejavaagent.chat;

import java.nio.charset.StandardCharsets;

/**
 * A picture attached to a question.
 *
 * @param type found from the content, never taken from the browser
 */
record Picture(String type, byte[] data) {

    static final int MAX_BYTES = 5_000_000;
    static final int MAX_PER_QUESTION = 4;

    static Picture of(byte[] data) {
        if (data.length > MAX_BYTES) {
            throw new IllegalArgumentException("A picture can have up to 5 MB");
        }
        String start = new String(data, 0, Math.min(data.length, 12), StandardCharsets.ISO_8859_1);
        if (start.startsWith("\u0089PNG\r\n\u001a\n")) {
            return new Picture("image/png", data);
        }
        if (start.startsWith("\u00ff\u00d8\u00ff")) {
            return new Picture("image/jpeg", data);
        }
        if (start.startsWith("GIF87a") || start.startsWith("GIF89a")) {
            return new Picture("image/gif", data);
        }
        if (start.startsWith("RIFF") && start.endsWith("WEBP")) {
            return new Picture("image/webp", data);
        }
        throw new IllegalArgumentException("Only PNG, JPEG, WebP and GIF pictures can be attached");
    }
}
