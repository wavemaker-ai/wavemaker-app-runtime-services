/*******************************************************************************
 * Copyright (C) 2025-2026 WaveMaker, Inc. All Rights Reserved.
 *
 * This software is the confidential and proprietary information of WaveMaker, Inc.
 * You shall not disclose such Confidential Information and shall use it only in accordance with the
 * terms of the source code license agreement you entered into with WaveMaker, Inc.
 ******************************************************************************/
package com.wavemaker.runtime.security.session;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import javax.sql.DataSource;

import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.testcontainers.mysql.MySQLContainer;
import org.testcontainers.utility.DockerImageName;

import com.wavemaker.runtime.data.support.MySqlDriver;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * {@link JdbcSessionScriptInitializer}, which creates Spring Session's JDBC tables for an app that keeps its HTTP
 * sessions in its database, on a real MySQL and a real MariaDB server, run only with {@code -Dwm.test.db=mysql}. Spring
 * Session ships a schema-mysql.sql and no schema-mariadb.sql, so on MariaDB, which reports itself as such, the
 * initializer has to pick the MySQL script.
 */
@EnabledIfSystemProperty(named = "wm.test.db", matches = "mysql")
class JdbcSessionScriptInitializerMySqlIntegrationTest {

    // One container per server image, started on first use; Ryuk stops them with the JVM.
    private static final Map<String, MySQLContainer> SERVERS = new HashMap<>();

    private static MySQLContainer server(String image) {
        return SERVERS.computeIfAbsent(image, name -> {
            DockerImageName imageName = name.startsWith("mariadb")
                ? DockerImageName.parse(name).asCompatibleSubstituteFor("mysql") : DockerImageName.parse(name);
            MySQLContainer container = new MySQLContainer(imageName)
                .withDatabaseName("session_test")
                .withUsername("root")
                .withPassword("runtimedb");
            container.start();
            return container;
        });
    }

    /** A new, empty database on the server, as an app's own database is before its first start. */
    private static DataSource newDatabase(MySQLContainer server) throws SQLException {
        String database = "session_" + UUID.randomUUID().toString().replace("-", "");
        try (Connection connection = dataSource(server, "session_test").getConnection();
             Statement statement = connection.createStatement()) {
            statement.execute("CREATE DATABASE `" + database + "`");
        }
        return dataSource(server, database);
    }

    private static DataSource dataSource(MySQLContainer server, String database) {
        MySqlDriver driver = MySqlDriver.current();
        return driver.dataSource(driver.url(server.getHost(), server.getMappedPort(3306), database),
            server.getUsername(), server.getPassword());
    }

    private static List<String> tables(DataSource dataSource) throws SQLException {
        List<String> tables = new ArrayList<>();
        try (Connection connection = dataSource.getConnection();
             Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery("select TABLE_NAME from information_schema.TABLES "
                 + "where TABLE_SCHEMA = database() order by TABLE_NAME")) {
            while (resultSet.next()) {
                tables.add(resultSet.getString(1));
            }
        }
        return tables;
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"mysql:8.4", "mariadb:11.4"})
    void theSessionTablesAreCreatedWithTheMySqlScript(String image) throws SQLException {
        DataSource dataSource = newDatabase(server(image));

        new JdbcSessionScriptInitializer(dataSource).initializeScript();

        assertEquals(List.of("SPRING_SESSION", "SPRING_SESSION_ATTRIBUTES"), tables(dataSource));
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"mysql:8.4", "mariadb:11.4"})
    void onTheNextStartTheExistingTablesAndTheirSessionsAreKept(String image) throws SQLException {
        DataSource dataSource = newDatabase(server(image));
        new JdbcSessionScriptInitializer(dataSource).initializeScript();
        try (Connection connection = dataSource.getConnection();
             Statement statement = connection.createStatement()) {
            statement.execute("INSERT INTO SPRING_SESSION (PRIMARY_ID, SESSION_ID, CREATION_TIME, LAST_ACCESS_TIME, "
                + "MAX_INACTIVE_INTERVAL, EXPIRY_TIME) VALUES ('p1', 's1', 0, 0, 1800, 0)");
        }

        // Running the script again would fail on the existing tables; the initializer must see them and skip it.
        new JdbcSessionScriptInitializer(dataSource).initializeScript();

        try (Connection connection = dataSource.getConnection();
             Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery("SELECT COUNT(*) FROM SPRING_SESSION")) {
            resultSet.next();
            assertEquals(1, resultSet.getInt(1));
        }
    }
}
