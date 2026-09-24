package dev.leadlens.collection.internal.web;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/** Binds {@code leadlens.crawler.*} (≈ {@code services.Configure<T>(...)} in .NET). */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(WebsiteCrawlProperties.class)
class CrawlerConfiguration {}
