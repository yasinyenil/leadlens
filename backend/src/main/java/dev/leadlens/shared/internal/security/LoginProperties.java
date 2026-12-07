package dev.leadlens.shared.internal.security;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * {@code leadlens.login.*}: the brute-force lockout of {@code POST /api/v1/auth/login}.
 *
 * @param maxFailuresPerClient failed logins from one client address before it is locked out
 * @param maxFailuresPerUser failed logins for one user name, from anywhere, before the name is locked out. Higher than
 *     the per-client limit so a single attacker cannot lock the operator out as easily as they can lock themselves out
 * @param lockout how long a lockout lasts, and how long failures are remembered
 */
@ConfigurationProperties("leadlens.login")
record LoginProperties(
        @DefaultValue("5") int maxFailuresPerClient,
        @DefaultValue("20") int maxFailuresPerUser,
        @DefaultValue("15m") Duration lockout) {}
