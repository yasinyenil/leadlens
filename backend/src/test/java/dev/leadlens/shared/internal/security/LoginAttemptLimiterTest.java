package dev.leadlens.shared.internal.security;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;

class LoginAttemptLimiterTest {

    private final MutableClock clock = new MutableClock(Instant.parse("2026-12-07T10:00:00Z"));
    private final LoginAttemptLimiter limiter =
            new LoginAttemptLimiter(new LoginProperties(3, 5, Duration.ofMinutes(15)), clock);

    @Test
    void checkAllowed_fewerFailuresThanTheLimit_passes() {
        fail("10.0.0.1", "admin", 2);

        assertThatCode(() -> limiter.checkAllowed("10.0.0.1", "admin")).doesNotThrowAnyException();
    }

    @Test
    void checkAllowed_clientReachedTheLimit_isLockedOut() {
        fail("10.0.0.1", "admin", 3);

        assertThatThrownBy(() -> limiter.checkAllowed("10.0.0.1", "admin")).isInstanceOf(LoginLockedException.class);
        // another client may still try, the user name is below its own limit
        assertThatCode(() -> limiter.checkAllowed("10.0.0.2", "admin")).doesNotThrowAnyException();
    }

    @Test
    void checkAllowed_userNameReachedTheLimitFromManyClients_isLockedOutEverywhere() {
        for (int i = 0; i < 5; i++) {
            limiter.recordFailure("10.0.0." + i, "Admin");
        }

        assertThatThrownBy(() -> limiter.checkAllowed("10.9.9.9", "admin")).isInstanceOf(LoginLockedException.class);
    }

    @Test
    void checkAllowed_lockoutOver_passesAgain() {
        fail("10.0.0.1", "admin", 3);

        clock.advance(Duration.ofMinutes(15));

        assertThatCode(() -> limiter.checkAllowed("10.0.0.1", "admin")).doesNotThrowAnyException();
    }

    @Test
    void recordSuccess_afterFailures_resetsTheCount() {
        fail("10.0.0.1", "admin", 2);
        limiter.recordSuccess("10.0.0.1", "admin");
        fail("10.0.0.1", "admin", 2);

        assertThatCode(() -> limiter.checkAllowed("10.0.0.1", "admin")).doesNotThrowAnyException();
    }

    private void fail(String client, String username, int times) {
        for (int i = 0; i < times; i++) {
            limiter.recordFailure(client, username);
        }
    }

    private static final class MutableClock extends Clock {
        private Instant now;

        MutableClock(Instant now) {
            this.now = now;
        }

        void advance(Duration duration) {
            now = now.plus(duration);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }
}
