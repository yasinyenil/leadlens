package dev.leadlens.shared.internal;

import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Turns on {@code @Scheduled} for light in-process work such as refreshing metrics (S3-06). Anything that must
 * survive a restart, retry or show up in the job dashboard stays a JobRunr job (ADR-0003).
 */
@Configuration(proxyBeanMethods = false)
@EnableScheduling
class SchedulingConfiguration {}
