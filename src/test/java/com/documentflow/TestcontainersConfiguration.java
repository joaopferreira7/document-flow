package com.documentflow;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.test.context.DynamicPropertyRegistrar;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.rabbitmq.RabbitMQContainer;
import org.testcontainers.utility.DockerImageName;

/**
 * Mesmas imagens do compose.yaml. O PostgreSQL não usa @ServiceConnection de propósito:
 * ela ligaria a aplicação e o Flyway com o mesmo superusuário e esconderia a separação de permissões.
 */
@TestConfiguration(proxyBeanMethods = false)
public class TestcontainersConfiguration {

    public static final String MIGRATOR_USER = "documentflow_migrator";
    public static final String MIGRATOR_PASSWORD = "migrator";
    public static final String APP_USER = "documentflow_app";
    public static final String APP_PASSWORD = "app";

    @Bean
    PostgreSQLContainer postgresContainer() {
        return new PostgreSQLContainer(DockerImageName.parse("postgres:18")).withInitScript("db/roles.sql");
    }

    @Bean
    DynamicPropertyRegistrar databaseProperties(PostgreSQLContainer postgres) {
        return registry -> {
            registry.add("spring.datasource.url", postgres::getJdbcUrl);
            registry.add("spring.datasource.username", () -> APP_USER);
            registry.add("spring.datasource.password", () -> APP_PASSWORD);
            registry.add("spring.flyway.user", () -> MIGRATOR_USER);
            registry.add("spring.flyway.password", () -> MIGRATOR_PASSWORD);
            registry.add("spring.flyway.placeholders.app_role", () -> APP_USER);
            registry.add("documentflow.security.jwt.allow-ephemeral-key", () -> "true");
        };
    }

    @Bean
    @ServiceConnection
    RabbitMQContainer rabbitContainer() {
        return new RabbitMQContainer(DockerImageName.parse("rabbitmq:4-management"));
    }
}
