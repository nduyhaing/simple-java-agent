package com.simplejavaagent.account;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.crypto.encrypt.Encryptors;
import org.springframework.security.crypto.encrypt.TextEncryptor;
import org.springframework.stereotype.Component;

/** Encrypts API keys and access tokens before they are stored. */
@Component
public class SecretBox {

    private static final int MIN_LENGTH = 32;
    /** Does not need to be secret or unique, because the app secret is random and long. */
    private static final String SALT = "73696d706c656a61";

    private final TextEncryptor encryptor;

    SecretBox(@Value("${app.secret}") String secret) {
        if (secret.length() < MIN_LENGTH) {
            throw new IllegalStateException("Set APP_SECRET to a random text of at least " + MIN_LENGTH + " characters");
        }
        this.encryptor = Encryptors.delux(secret, SALT);
    }

    public String encrypt(String text) {
        return text == null ? null : encryptor.encrypt(text);
    }

    public String decrypt(String text) {
        return text == null ? null : encryptor.decrypt(text);
    }
}
