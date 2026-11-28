package io.github.oct8hacker.ledger.db;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.flyway.autoconfigure.FlywayConfigurationCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Wires {@link AppRoleProvisioner} into Spring Boot's Flyway (W1, FR-4.1).
 *
 * <p>The role name and password are the application's own datasource credentials
 * ({@code DB_APP_USERNAME} / {@code DB_APP_PASSWORD}), so the role Flyway provisions is always the
 * one the application connects as. The password is never a Flyway placeholder.
 */
@Configuration(proxyBeanMethods = false)
public class AppRoleConfiguration {

    @Bean
    FlywayConfigurationCustomizer appRoleProvisioning(
            @Value("${spring.datasource.username}") String appUser,
            @Value("${spring.datasource.password}") String appPassword) {
        AppRoleProvisioner provisioner = new AppRoleProvisioner(appUser, appPassword);
        return provisioner::applyTo;
    }
}
