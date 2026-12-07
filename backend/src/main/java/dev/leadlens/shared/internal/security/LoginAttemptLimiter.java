package dev.leadlens.shared.internal.security;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Component;

/**
 * Locks out a client address or a user name after too many failed logins. bcrypt-12 makes each guess slow; this makes
 * the number of guesses small. In memory on purpose: a single instance, and a restart forgetting the counters is fine
 * (≈ ASP.NET Core Identity's {@code LockoutOptions}, without the user store).
 */
@Component
class LoginAttemptLimiter {

    /** Bounds the memory an attacker can make us use by rotating addresses or user names. */
    static final int MAX_TRACKED_KEYS = 10_000;

    private final LoginProperties properties;
    private final Clock clock;
    private final Map<String, Failures> failures = new ConcurrentHashMap<>();

    LoginAttemptLimiter(LoginProperties properties) {
        this(properties, Clock.systemUTC());
    }

    LoginAttemptLimiter(LoginProperties properties, Clock clock) {
        this.properties = properties;
        this.clock = clock;
    }

    /**
     * @throws LoginLockedException if the client or the user name is locked out. Checked before the password, so a
     *     locked-out attacker learns nothing from further guesses
     */
    void checkAllowed(String clientAddress, String username) {
        Instant now = clock.instant();
        Duration wait = longest(
                remainingLockout(clientKey(clientAddress), properties.maxFailuresPerClient(), now),
                remainingLockout(userKey(username), properties.maxFailuresPerUser(), now));
        if (wait.isPositive()) {
            throw new LoginLockedException(wait);
        }
    }

    void recordFailure(String clientAddress, String username) {
        Instant now = clock.instant();
        if (failures.size() >= MAX_TRACKED_KEYS) {
            failures.values().removeIf(entry -> entry.expired(now, properties.lockout()));
        }
        if (failures.size() >= MAX_TRACKED_KEYS) {
            // Still full: someone is flooding us. Keep counting the user name, which is what protects the account.
            failures.compute(userKey(username), (key, entry) -> increment(entry, now));
            return;
        }
        failures.compute(clientKey(clientAddress), (key, entry) -> increment(entry, now));
        failures.compute(userKey(username), (key, entry) -> increment(entry, now));
    }

    void recordSuccess(String clientAddress, String username) {
        failures.remove(clientKey(clientAddress));
        failures.remove(userKey(username));
    }

    private Failures increment(Failures entry, Instant now) {
        if (entry == null || entry.expired(now, properties.lockout())) {
            return new Failures(1, now);
        }
        return new Failures(entry.count() + 1, now);
    }

    private Duration remainingLockout(String key, int maxFailures, Instant now) {
        Failures entry = failures.get(key);
        if (entry == null || entry.count() < maxFailures) {
            return Duration.ZERO;
        }
        Duration remaining = Duration.between(now, entry.lastFailure().plus(properties.lockout()));
        return remaining.isNegative() ? Duration.ZERO : remaining;
    }

    private static Duration longest(Duration a, Duration b) {
        return a.compareTo(b) >= 0 ? a : b;
    }

    private static String clientKey(String clientAddress) {
        return "client:" + clientAddress;
    }

    private static String userKey(String username) {
        return "user:" + username.trim().toLowerCase(Locale.ROOT);
    }

    /** Failures since the last success; the lockout runs from the last one. */
    private record Failures(int count, Instant lastFailure) {

        boolean expired(Instant now, Duration lockout) {
            return !lastFailure.plus(lockout).isAfter(now);
        }
    }
}
