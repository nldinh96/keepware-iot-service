package com.kepware.iot.config;

import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

class PostgresDatabaseInitializerTest {

    @Test
    void parsePostgresUrl_extractsAdminUrlAndDbName() {
        Optional<PostgresDatabaseInitializer.PostgresTarget> result =
                PostgresDatabaseInitializer.parsePostgresUrl("jdbc:postgresql://localhost:5432/kepware_iot");

        assertThat(result).isPresent();
        assertThat(result.get().adminUrl()).isEqualTo("jdbc:postgresql://localhost:5432/postgres");
        assertThat(result.get().databaseName()).isEqualTo("kepware_iot");
    }

    @Test
    void parsePostgresUrl_preservesQueryParameters() {
        Optional<PostgresDatabaseInitializer.PostgresTarget> result =
                PostgresDatabaseInitializer.parsePostgresUrl(
                        "jdbc:postgresql://127.0.0.1:5432/kepware_iot?sslmode=disable&currentSchema=public");

        assertThat(result).isPresent();
        assertThat(result.get().adminUrl())
                .isEqualTo("jdbc:postgresql://127.0.0.1:5432/postgres?sslmode=disable&currentSchema=public");
        assertThat(result.get().databaseName()).isEqualTo("kepware_iot");
    }

    @Test
    void parsePostgresUrl_ignoresNonPostgresOrMaintenanceDb() {
        assertThat(PostgresDatabaseInitializer.parsePostgresUrl("jdbc:h2:mem:kepware_test;MODE=PostgreSQL")).isEmpty();
        assertThat(PostgresDatabaseInitializer.parsePostgresUrl("jdbc:postgresql://localhost:5432/postgres")).isEmpty();
        assertThat(PostgresDatabaseInitializer.parsePostgresUrl("jdbc:postgresql://localhost:5432/")).isEmpty();
        assertThat(PostgresDatabaseInitializer.parsePostgresUrl(null)).isEmpty();
    }

    @Test
    void parsePostgresUrl_rejectsUnsafeDbNames() {
        assertThat(PostgresDatabaseInitializer.parsePostgresUrl(
                "jdbc:postgresql://localhost:5432/kepware_iot;DROP TABLE users")).isEmpty();
        assertThat(PostgresDatabaseInitializer.parsePostgresUrl(
                "jdbc:postgresql://localhost:5432/kepware\"iot")).isEmpty();
    }
}
