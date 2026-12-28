package com.spendwise.testinfra;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.testcontainers.containers.PostgreSQLContainer;

/** A context-managed PostgreSQL 18 database for Spring integration tests. */
@TestConfiguration(proxyBeanMethods = false)
public class PostgresTestcontainersConfiguration {

    @Bean
    @ServiceConnection
    PostgreSQLContainer<?> spendWisePostgresContainer() {
        return new PostgreSQLContainer<>("postgres:18")
                .withDatabaseName("spendwise_test");
    }
}
