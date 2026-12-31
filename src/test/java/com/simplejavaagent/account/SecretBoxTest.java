package com.simplejavaagent.account;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class SecretBoxTest {

    private final SecretBox box = new SecretBox("0123456789abcdef0123456789abcdef");

    @Test
    void decryptsWhatItEncrypted() {
        String encrypted = box.encrypt("api-key");

        assertThat(encrypted).doesNotContain("api-key");
        assertThat(box.decrypt(encrypted)).isEqualTo("api-key");
    }

    @Test
    void keepsNull() {
        assertThat(box.encrypt(null)).isNull();
        assertThat(box.decrypt(null)).isNull();
    }

    @Test
    void treatsWhatAnotherSecretEncryptedAsMissing() {
        SecretBox other = new SecretBox("another-secret-another-secret-another");

        assertThat(box.decrypt(other.encrypt("api-key"))).isNull();
        assertThat(box.decrypt("not encrypted")).isNull();
    }

    @Test
    void refusesShortSecrets() {
        assertThatThrownBy(() -> new SecretBox("short")).hasMessageContaining("APP_SECRET");
    }
}
