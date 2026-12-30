package com.simplejavaagent.chat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.util.HexFormat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class PictureTest {

    @ParameterizedTest
    @CsvSource({"89504E470D0A1A0A00000000, image/png", "FFD8FFE000104A4649460001, image/jpeg",
            "474946383961010001000000, image/gif", "524946460000000057454250, image/webp"})
    void knowsPicturesByTheirContent(String start, String type) {
        assertThat(Picture.of(HexFormat.of().parseHex(start)).type()).isEqualTo(type);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "<svg xmlns='http://www.w3.org/2000/svg'/>", "<html>", "RIFF0000WAVE"})
    void refusesEverythingElse(String content) {
        assertThatThrownBy(() -> Picture.of(content.getBytes(StandardCharsets.UTF_8)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void refusesLargePictures() {
        assertThatThrownBy(() -> Picture.of(new byte[Picture.MAX_BYTES + 1])).hasMessageContaining("5 MB");
    }
}
