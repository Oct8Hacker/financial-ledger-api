package io.github.oct8hacker.ledger.posting;

import org.springframework.context.annotation.Configuration;
import org.springframework.resilience.annotation.EnableResilientMethods;

/** Enables Spring's {@code @Retryable} for the outer posting bean (ADR-001). */
@Configuration(proxyBeanMethods = false)
@EnableResilientMethods
public class RetryConfiguration {
}
