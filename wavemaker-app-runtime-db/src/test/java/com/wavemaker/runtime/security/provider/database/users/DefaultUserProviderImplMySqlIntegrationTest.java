/*******************************************************************************
 * Copyright (C) 2025-2026 WaveMaker, Inc. All Rights Reserved.
 *
 * This software is the confidential and proprietary information of WaveMaker, Inc.
 * You shall not disclose such Confidential Information and shall use it only in accordance with the
 * terms of the source code license agreement you entered into with WaveMaker, Inc.
 ******************************************************************************/
package com.wavemaker.runtime.security.provider.database.users;

import java.lang.reflect.Method;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.mockito.Mockito;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.support.PropertySourcesPlaceholderConfigurer;
import org.springframework.core.env.MapPropertySource;
import org.springframework.security.core.userdetails.UserDetails;
import org.testcontainers.mysql.MySQLContainer;

import com.wavemaker.runtime.commons.file.manager.ExportedFileManager;
import com.wavemaker.runtime.data.DataServiceAutoConfiguration;
import com.wavemaker.runtime.data.DataServiceBeansRegistrar;
import com.wavemaker.runtime.data.dao.DatabaseQueryExecutor;
import com.wavemaker.runtime.data.dao.DatabaseQueryExecutorFactory;
import com.wavemaker.runtime.data.dao.QueryType;
import com.wavemaker.runtime.data.support.MySqlDriver;
import com.wavemaker.runtime.security.WMUserDetails;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link DefaultUserProviderImpl}, the database security provider's user lookup, on a real MySQL through a data
 * service's query executors, run only with {@code -Dwm.test.db=mysql}. Its query returns the user's id, password, an
 * enabled flag and name; the flag is the literal 1 in the default query, and MySQL's driver hands back a different Java
 * type for it than other databases do, which decides whether the user may log in.
 */
@EnabledIfSystemProperty(named = "wm.test.db", matches = "mysql")
class DefaultUserProviderImplMySqlIntegrationTest {

    private static MySQLContainer mysql;
    private static AnnotationConfigApplicationContext context;
    private static String databaseName;

    @Configuration
    static class Infra {
        @Bean
        static PropertySourcesPlaceholderConfigurer placeholders() {
            return new PropertySourcesPlaceholderConfigurer();
        }

        @Bean
        ExportedFileManager exportedFileManager() {
            return Mockito.mock(ExportedFileManager.class);
        }
    }

    @BeforeAll
    static void startDataServiceWithAUserTable() throws SQLException {
        mysql = new MySQLContainer("mysql:8.4")
            .withDatabaseName("users_test")
            .withUsername("root")
            .withPassword("runtimedb");
        mysql.start();
        databaseName = "users_" + UUID.randomUUID().toString().replace("-", "");
        execute("users_test", "CREATE DATABASE `" + databaseName + "`");
        execute(databaseName, "CREATE TABLE User (userid INT PRIMARY KEY, username VARCHAR(50), password VARCHAR(50), "
            + "enabled INT)");
        execute(databaseName, "INSERT INTO User VALUES (1, 'alice', 'alicepw', 1), (2, 'bob', 'bobpw', 0)");

        Map<String, Object> props = new HashMap<>();
        props.put("db.svc1.url", MySqlDriver.current().url(mysql.getHost(), mysql.getMappedPort(3306), databaseName));
        props.put("db.svc1.driverClass", MySqlDriver.current().driverClass());
        props.put("db.svc1.username", mysql.getUsername());
        props.put("db.svc1.password", mysql.getPassword());
        props.put("db.svc1.maxPoolSize", "3");
        props.put("db.svc1.minPoolSize", "1");
        props.put("db.svc1.maxPageSize", "100");
        props.put("db.svc1.transactionTimeout", "30");
        props.put("db.svc1.dataSourceType", "WM_MANAGED_DATASOURCE");
        props.put("db.svc1.jndiName", "");
        props.put("db.svc1.dialect", "org.hibernate.dialect.MySQLDialect");
        props.put("db.svc1.hbm2ddl", "update");
        props.put("db.svc1.packages", "com.wavemaker.runtime.data.regsvc");

        context = new AnnotationConfigApplicationContext();
        context.getEnvironment().getPropertySources().addFirst(new MapPropertySource("test", props));
        context.register(Infra.class, DataServiceAutoConfiguration.class, DataServiceBeansRegistrar.class);
        context.refresh();
    }

    @AfterAll
    static void closeContextAndDropDatabase() throws SQLException {
        if (context != null) {
            context.close();
        }
        if (databaseName != null) {
            execute("users_test", "DROP DATABASE IF EXISTS `" + databaseName + "`");
        }
    }

    /**
     * The provider as the security configuration builds it: the data service's name, its executors (looked up the
     * way DefaultDatabaseQueryExecutorFactory does, by bean name) and the query, with "?" turned into :username.
     */
    private static DefaultUserProviderImpl provider(String query, boolean hql) {
        DefaultUserProviderImpl provider = new DefaultUserProviderImpl();
        provider.setServiceName("svc1");
        provider.setHql(hql);
        provider.setExecutorFactory(new DatabaseQueryExecutorFactory() {
            @Override
            public DatabaseQueryExecutor getExecutor(String serviceName, QueryType queryType) {
                return context.getBean(serviceName + (queryType == QueryType.NATIVE_SQL ? "Native" : "Hql")
                    + "QueryExecutor", DatabaseQueryExecutor.class);
            }

            @Override
            public DatabaseQueryExecutor getExecutor(String serviceName, boolean isNative) {
                return getExecutor(serviceName, isNative ? QueryType.NATIVE_SQL : QueryType.HQL);
            }
        });
        if (query != null) {
            provider.setUsersByUsernameQuery(query);
        }
        try {
            Method init = DefaultUserProviderImpl.class.getDeclaredMethod("init");
            init.setAccessible(true);
            init.invoke(provider);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
        return provider;
    }

    @Test
    void theLiteralOneOfTheDefaultQueryComesBackFromMySqlAsALong() {
        // MySQL types an integer literal BIGINT, which the driver reads as a Long, not the Integer or BigInteger
        // getWmUser handles.
        Object one = context.getBean("svc1NativeQueryExecutor", DatabaseQueryExecutor.class)
            .execute("SELECT userid, password, 1, username FROM User WHERE username = :username",
                Map.of("username", "alice"))
            .get(0).get("2");

        assertEquals(Long.class, one.getClass());
    }

    @Test
    void theDefaultQueryLoadsAnEnabledUser() {
        // SELECT userid, password, 1, username FROM User WHERE username = ?
        UserDetails user = provider(null, false).loadUser("alice");

        assertNotNull(user);
        assertEquals("1", ((WMUserDetails) user).getUserId());
        assertEquals("alice", user.getUsername());
        assertEquals("alicepw", user.getPassword());
        // The 1 is a Long on MySQL (see above); the user must still be enabled, or nobody can log in.
        assertTrue(user.isEnabled());
    }

    @Test
    void anEnabledColumnDecidesWhetherTheUserIsEnabled() {
        DefaultUserProviderImpl provider = provider(
            "SELECT userid, password, enabled, username FROM User WHERE username = ?", false);

        assertTrue(provider.loadUser("alice").isEnabled());
        assertFalse(provider.loadUser("bob").isEnabled());
    }

    @Test
    void anUnknownUserIsNotFound() {
        assertNull(provider(null, false).loadUser("carol"));
    }

    @Test
    void anHqlQueryLoadsAnEnabledUser() {
        // Studio's HQL form, over an entity of the data service; the literal 1 comes back as an Integer.
        execute(databaseName, "INSERT INTO Widget (name) VALUES ('dave')");
        UserDetails user = provider("SELECT w.id, w.name, 1, w.name FROM Widget w WHERE w.name = ?", true)
            .loadUser("dave");

        assertNotNull(user);
        assertEquals("dave", user.getUsername());
        assertTrue(user.isEnabled());
    }

    private static void execute(String database, String sql) {
        try (Connection connection = DriverManager.getConnection(
                MySqlDriver.current().url(mysql.getHost(), mysql.getMappedPort(3306), database),
                mysql.getUsername(), mysql.getPassword());
             Statement statement = connection.createStatement()) {
            statement.execute(sql);
        } catch (SQLException e) {
            throw new IllegalStateException(sql, e);
        }
    }
}
