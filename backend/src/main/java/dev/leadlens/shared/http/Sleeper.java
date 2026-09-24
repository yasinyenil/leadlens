package dev.leadlens.shared.http;

import java.time.Duration;

/** Pausing, behind an interface so tests do not actually wait five seconds. */
interface Sleeper {

    void sleep(Duration duration);

    static Sleeper real() {
        return duration -> {
            if (duration.isPositive()) {
                try {
                    Thread.sleep(duration);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new PoliteHttpException("interrupted while waiting for a polite slot", e);
                }
            }
        };
    }
}
