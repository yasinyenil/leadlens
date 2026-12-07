package dev.leadlens.shared.internal.security;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * The single operator account (ADR-0009). Credentials come from the environment or the repo-root .env, never from a
 * committed file.
 *
 * @param username login name, {@code LEADLENS_ADMIN_USER}
 * @param passwordHash bcrypt hash, {@code LEADLENS_ADMIN_PASSWORD_HASH}. Blank means "generate a random password at
 *     startup and log it", which keeps a fresh checkout runnable
 * @param requirePasswordHash refuse to start without {@code passwordHash} instead of generating and logging a
 *     password. Set in the docker profile, where logs are shared
 */
@ConfigurationProperties("leadlens.admin")
record AdminUserProperties(String username, String passwordHash, boolean requirePasswordHash) {

    boolean hasPasswordHash() {
        return passwordHash != null && !passwordHash.isBlank();
    }
}
