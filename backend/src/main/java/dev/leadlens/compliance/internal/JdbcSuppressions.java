package dev.leadlens.compliance.internal;

import dev.leadlens.compliance.SuppressionKeys;
import dev.leadlens.compliance.Suppressions;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class JdbcSuppressions implements Suppressions {

    private final JdbcClient jdbc;

    JdbcSuppressions(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Matcher matcher() {
        Set<String> hashes = jdbc.sql("select value_hash from suppression_entry").query(String.class).list().stream()
                .collect(Collectors.toUnmodifiableSet());
        return (kind, value) -> value != null && !value.isBlank() && hashes.contains(SuppressionKeys.hash(kind, value));
    }
}
