/*******************************************************************************
 * Copyright (C) 2025-2026 WaveMaker, Inc. All Rights Reserved.
 *
 * This software is the confidential and proprietary information of WaveMaker, Inc.
 * You shall not disclose such Confidential Information and shall use it only in accordance with the
 * terms of the source code license agreement you entered into with WaveMaker, Inc.
 ******************************************************************************/
package com.wavemaker.runtime.data;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import jakarta.persistence.EntityManagerFactory;

import org.hibernate.dialect.Dialect;
import org.hibernate.engine.spi.SessionFactoryImplementor;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.Mockito;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.support.PropertySourcesPlaceholderConfigurer;
import org.springframework.core.env.MapPropertySource;
import org.testcontainers.mysql.MySQLContainer;
import org.testcontainers.utility.DockerImageName;

import com.wavemaker.runtime.commons.file.manager.ExportedFileManager;
import com.wavemaker.runtime.data.dao.WMGenericDao;
import com.wavemaker.runtime.data.regsvc.Widget;
import com.wavemaker.runtime.data.regsvc.service.WidgetService;
import com.wavemaker.runtime.data.support.MySqlDriver;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * A data service started by {@link DataServiceBeansRegistrar} on a real MariaDB server, run only with
 * {@code -Dwm.test.db=mysql}. Studio's MySQL database type covers MariaDB servers too (DBType.MYSQL), and an app made
 * before the upgrade may name one of the MariaDB dialects Hibernate 7 removed, which {@link HibernatePropertiesFactoryBean}
 * maps to Hibernate's MariaDBDialect; an app made since names Hibernate's MySQLDialect (MySqlDetails), whatever the
 * server. Every one of them has to start the service on that dialect, connected with the driver from
 * {@code -Dwm.test.mysql.driver} (see {@link MySqlDriver}).
 */
@EnabledIfSystemProperty(named = "wm.test.db", matches = "mysql")
class DataServiceBeansRegistrarMariaDbIntegrationTest {

    private static MySQLContainer mariadb;

    private AnnotationConfigApplicationContext context;
    private String databaseName;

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
    static void startMariaDb() {
        // There is no MariaDB module among the test dependencies; the MySQL container runs the MariaDB image, which takes
        // the same MYSQL_* settings. As root, which may create and drop the database of each test. Ryuk stops it with the
        // JVM.
        mariadb = new MySQLContainer(DockerImageName.parse("mariadb:11.4").asCompatibleSubstituteFor("mysql"))
            .withDatabaseName("registrar_test")
            .withUsername("root")
            .withPassword("runtimedb");
        mariadb.start();
    }

    @AfterEach
    void closeContextAndDropDatabase() throws SQLException {
        if (context != null) {
            context.close();
        }
        if (databaseName != null) {
            execute("DROP DATABASE IF EXISTS `" + databaseName + "`");
        }
    }

    static Arguments[] dialects() {
        return new Arguments[]{
            // What Hibernate 7 has for MariaDB.
            Arguments.of("org.hibernate.dialect.MariaDBDialect", org.hibernate.dialect.MariaDBDialect.class),
            // Names an app made before the upgrade may hold; Hibernate 7 no longer has these classes.
            Arguments.of("org.hibernate.dialect.MariaDB10Dialect", org.hibernate.dialect.MariaDBDialect.class),
            Arguments.of("org.hibernate.dialect.MariaDB53Dialect", org.hibernate.dialect.MariaDBDialect.class),
            Arguments.of("org.hibernate.dialect.MariaDB102Dialect", org.hibernate.dialect.MariaDBDialect.class),
            Arguments.of("org.hibernate.dialect.MariaDB103Dialect", org.hibernate.dialect.MariaDBDialect.class),
            Arguments.of("org.hibernate.dialect.MariaDB106Dialect", org.hibernate.dialect.MariaDBDialect.class),
            // What Studio writes for a MySQL database today, the server being MariaDB.
            Arguments.of("org.hibernate.dialect.MySQLDialect", org.hibernate.dialect.MySQLDialect.class)};
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("dialects")
    void theServiceStartsOnTheMappedDialectAndItsGeneratedServiceWorks(String dialect,
                                                                       Class<? extends Dialect> expected)
        throws SQLException {
        start(dialect);

        SessionFactoryImplementor sessionFactory = context.getBean("svc1SessionFactory", EntityManagerFactory.class)
            .unwrap(SessionFactoryImplementor.class);
        assertEquals(expected, sessionFactory.getJdbcServices().getDialect().getClass());

        // The generated service, through the registrar's transaction manager, template and DAO.
        WidgetService service = context.getBean(WidgetService.class);
        Widget widget = new Widget();
        widget.setName("w1");
        Widget created = service.create(widget);
        assertNotNull(created.getId());
        assertEquals("w1", service.get(created.getId()).getName());
        assertEquals(1, context.getBean("svc1.WidgetDao", WMGenericDao.class).count());
    }

    private void start(String dialect) throws SQLException {
        databaseName = "registrar_" + UUID.randomUUID().toString().replace("-", "");
        execute("CREATE DATABASE `" + databaseName + "`");

        Map<String, Object> props = new HashMap<>();
        props.put("db.svc1.url", jdbcUrl(databaseName));
        props.put("db.svc1.driverClass", MySqlDriver.current().driverClass());
        props.put("db.svc1.username", mariadb.getUsername());
        props.put("db.svc1.password", mariadb.getPassword());
        props.put("db.svc1.maxPoolSize", "3");
        props.put("db.svc1.minPoolSize", "1");
        props.put("db.svc1.maxPageSize", "100");
        props.put("db.svc1.transactionTimeout", "30");
        props.put("db.svc1.dataSourceType", "WM_MANAGED_DATASOURCE");
        props.put("db.svc1.jndiName", "");
        props.put("db.svc1.dialect", dialect);
        props.put("db.svc1.hbm2ddl", "create");
        props.put("db.svc1.packages", "com.wavemaker.runtime.data.regsvc");

        context = new AnnotationConfigApplicationContext();
        context.getEnvironment().getPropertySources().addFirst(new MapPropertySource("test", props));
        context.register(Infra.class, DataServiceAutoConfiguration.class, DataServiceBeansRegistrar.class);
        context.refresh();
    }

    private static String jdbcUrl(String database) {
        return MySqlDriver.current().url(mariadb.getHost(), mariadb.getMappedPort(3306), database);
    }

    private static void execute(String sql) throws SQLException {
        try (Connection connection = DriverManager.getConnection(jdbcUrl("registrar_test"), mariadb.getUsername(),
                mariadb.getPassword());
             Statement statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }
}
