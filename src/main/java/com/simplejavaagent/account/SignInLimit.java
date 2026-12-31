package com.simplejavaagent.account;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.authentication.LockedException;

/**
 * Stops people from guessing passwords: after some wrong ones, a name has to wait.
 *
 * <p>It counts names, not addresses, because behind a proxy or Docker everyone seems to have the same address. Names
 * without an account count too, so that the answer does not tell which ones exist. A restart forgets everything.
 */
class SignInLimit {

    private static final Logger log = LoggerFactory.getLogger(SignInLimit.class);
    private static final int CLEAN_UP_ABOVE = 1_000;

    /** @param until when the tries are forgotten */
    private record Tries(int count, Instant until) {
    }

    static final class TooManyTriesException extends LockedException {

        private final Duration wait;

        TooManyTriesException(Duration wait) {
            super("Too many wrong passwords. Try again in " + minutes(wait));
            this.wait = wait;
        }

        long seconds() {
            return wait.toSeconds() + 1;
        }

        private static String minutes(Duration wait) {
            long minutes = wait.plusSeconds(59).toMinutes();
            return minutes <= 1 ? "a minute" : minutes + " minutes";
        }
    }

    private final ConcurrentMap<String, Tries> names = new ConcurrentHashMap<>();
    private final int maxTries;
    private final Duration wait;
    private final Clock clock;

    SignInLimit(int maxTries, Duration wait, Clock clock) {
        this.maxTries = maxTries;
        this.wait = wait;
        this.clock = clock;
    }

    /** Counts a try before the password is checked, so that many at the same time do not get around the limit. */
    void begin(String name) {
        Instant now = clock.instant();
        if (names.size() > CLEAN_UP_ABOVE) {
            names.values().removeIf(tries -> !tries.until().isAfter(now));
        }
        Tries tries = names.compute(key(name), (key, before) -> {
            if (before == null || !before.until().isAfter(now)) {
                return new Tries(1, now.plus(wait));
            }
            // One more than allowed marks a refused try. Those do not make the wait longer.
            return before.count() >= maxTries
                    ? new Tries(maxTries + 1, before.until())
                    : new Tries(before.count() + 1, now.plus(wait));
        });
        if (tries.count() > maxTries) {
            throw new TooManyTriesException(Duration.between(now, tries.until()));
        }
        if (tries.count() == maxTries) {
            log.warn("Someone used the last of {} tries to sign in with the same name", maxTries);
        }
    }

    /** Forgets the tries, after the right password or when an administrator sets a new one. */
    void clear(String name) {
        names.remove(key(name));
    }

    private static String key(String name) {
        return name.toLowerCase(Locale.ROOT); // Names are the same in any case.
    }
}
