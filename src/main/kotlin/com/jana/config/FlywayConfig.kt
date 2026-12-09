package com.jana.config

import org.springframework.boot.autoconfigure.flyway.FlywayMigrationStrategy
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

@Configuration
class FlywayConfig {

    /**
     * Automatically runs Flyway repair before migration to automatically resolve
     * checksum mismatches on edited migration files during development.
     */
    @Bean
    fun flywayMigrationStrategy(): FlywayMigrationStrategy {
        return FlywayMigrationStrategy { flyway ->
            flyway.repair()
            flyway.migrate()
        }
    }
}
