package dev.leadlens.shared.internal;

import dev.leadlens.shared.http.PoliteHttpClient;
import dev.leadlens.shared.http.PoliteHttpProperties;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Wires the one {@link PoliteHttpClient} every connector shares (docs/08). */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(PoliteHttpProperties.class)
class HttpConfiguration {

    @Bean
    PoliteHttpClient politeHttpClient(PoliteHttpProperties properties, MeterRegistry meters) {
        return new PoliteHttpClient(properties, meters);
    }
}
