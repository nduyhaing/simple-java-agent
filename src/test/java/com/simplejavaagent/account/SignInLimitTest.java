package com.simplejavaagent.account;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.IntStream;

import com.simplejavaagent.account.SignInLimit.TooManyTriesException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class SignInLimitTest {

    private final Clock clock = mock(Clock.class);
    private final SignInLimit limit = new SignInLimit(3, Duration.ofMinutes(15), clock);

    @BeforeEach
    void start() {
        minute(0);
    }

    @Test
    void makesANameWaitAfterTooManyTries() {
        use(3);

        minute(10);
        assertThatThrownBy(() -> limit.begin("PERSON")).isInstanceOf(TooManyTriesException.class)
                .hasMessage("Too many wrong passwords. Try again in 5 minutes");
        assertThatCode(() -> limit.begin("other")).doesNotThrowAnyException();

        minute(15); // The refused try did not make it longer.
        use(3);
        assertThatThrownBy(() -> limit.begin("person")).isInstanceOf(TooManyTriesException.class);
    }

    @Test
    void startsAgainAfterTheRightPassword() {
        use(2);
        limit.clear("Person");

        assertThatCode(() -> use(3)).doesNotThrowAnyException();
    }

    @Test
    void countsTriesAtTheSameTime() {
        AtomicInteger allowed = new AtomicInteger();
        try (ExecutorService guesses = Executors.newVirtualThreadPerTaskExecutor()) {
            IntStream.range(0, 200).forEach(number -> guesses.submit(() -> {
                limit.begin("person");
                allowed.incrementAndGet();
            }));
        }

        assertThat(allowed).hasValue(3);
    }

    private void use(int tries) {
        for (int i = 0; i < tries; i++) {
            limit.begin("person");
        }
    }

    private void minute(int minute) {
        given(clock.instant()).willReturn(Instant.EPOCH.plus(Duration.ofMinutes(minute)));
    }
}
