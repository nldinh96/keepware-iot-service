package com.kepware.iot.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.BeansException;
import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.context.EnvironmentAware;
import org.springframework.core.Ordered;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Optional;
import java.util.Properties;
import java.util.regex.Pattern;

/**
 * Ensures the configured PostgreSQL database exists before DataSource and Flyway initialize.
 * Skips non-PostgreSQL datasources (e.g. H2 in tests) and degrades gracefully if the user
 * lacks CREATEDB privileges or the server is not yet reachable.
 */
@Component
public class PostgresDatabaseInitializer implements BeanFactoryPostProcessor, EnvironmentAware, Ordered {

    private static final Logger log = LoggerFactory.getLogger(PostgresDatabaseInitializer.class);
    private static final String POSTGRES_PREFIX = "jdbc:postgresql://";
    private static final String DUPLICATE_DATABASE_SQL_STATE = "42P04";
    private static final Pattern SAFE_DB_NAME = Pattern.compile("^[a-zA-Z0-9_-]+$");

    private Environment environment;

    @Override
    public void setEnvironment(Environment environment) {
        this.environment = environment;
    }

    @Override
    public int getOrder() {
        return Ordered.HIGHEST_PRECEDENCE;
    }

    @Override
    public void postProcessBeanFactory(ConfigurableListableBeanFactory beanFactory) throws BeansException {
        if (environment == null) {
            return;
        }
        boolean autoCreate = environment.getProperty("kepware.database.auto-create", Boolean.class, true);
        if (!autoCreate) {
            return;
        }

        String url = environment.getProperty("spring.datasource.url");
        Optional<PostgresTarget> parsed = parsePostgresUrl(url);
        if (parsed.isEmpty()) {
            return;
        }

        String username = environment.getProperty("spring.datasource.username", "");
        String password = environment.getProperty("spring.datasource.password", "");
        ensureDatabaseExists(parsed.get(), username, password);
    }

    static Optional<PostgresTarget> parsePostgresUrl(String url) {
        if (url == null || !url.startsWith(POSTGRES_PREFIX)) {
            return Optional.empty();
        }

        int queryIdx = url.indexOf('?');
        String basePart = queryIdx >= 0 ? url.substring(0, queryIdx) : url;
        String queryPart = queryIdx >= 0 ? url.substring(queryIdx) : "";

        int slashIdx = basePart.indexOf('/', POSTGRES_PREFIX.length());
        if (slashIdx < 0 || slashIdx == basePart.length() - 1) {
            return Optional.empty();
        }

        String dbName = basePart.substring(slashIdx + 1);
        if (dbName.isBlank() || "postgres".equalsIgnoreCase(dbName)) {
            return Optional.empty();
        }
        if (!SAFE_DB_NAME.matcher(dbName).matches()) {
            log.warn("Skipping auto-create for unsupported PostgreSQL database name '{}'", dbName);
            return Optional.empty();
        }

        String adminUrl = basePart.substring(0, slashIdx + 1) + "postgres" + queryPart;
        return Optional.of(new PostgresTarget(adminUrl, dbName));
    }

    static void ensureDatabaseExists(PostgresTarget target, String username, String password) {
        Properties props = new Properties();
        if (username != null && !username.isEmpty()) {
            props.setProperty("user", username);
        }
        if (password != null && !password.isEmpty()) {
            props.setProperty("password", password);
        }
        props.setProperty("connectTimeout", "5");

        try (Connection conn = DriverManager.getConnection(target.adminUrl(), props)) {
            if (databaseExists(conn, target.databaseName())) {
                return;
            }
            try (Statement stmt = conn.createStatement()) {
                stmt.execute("CREATE DATABASE \"" + target.databaseName() + "\"");
                log.info("Created missing PostgreSQL database '{}'", target.databaseName());
            } catch (SQLException ex) {
                if (DUPLICATE_DATABASE_SQL_STATE.equals(ex.getSQLState())) {
                    log.debug("PostgreSQL database '{}' was created concurrently", target.databaseName());
                } else {
                    log.warn("Could not auto-create PostgreSQL database '{}': {}", target.databaseName(), ex.getMessage());
                }
            }
        } catch (SQLException ex) {
            log.warn("Skipping PostgreSQL database auto-create check for '{}': {}", target.databaseName(), ex.getMessage());
        }
    }

    private static boolean databaseExists(Connection conn, String databaseName) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement("SELECT 1 FROM pg_database WHERE datname = ?")) {
            ps.setString(1, databaseName);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        }
    }

    record PostgresTarget(String adminUrl, String databaseName) {
    }
}
