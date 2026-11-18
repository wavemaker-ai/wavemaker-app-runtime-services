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

import org.hibernate.engine.spi.SessionFactoryImplementor;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mockito;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.support.PropertySourcesPlaceholderConfigurer;
import org.springframework.core.env.MapPropertySource;
import org.testcontainers.postgresql.PostgreSQLContainer;

import com.wavemaker.runtime.commons.file.manager.ExportedFileManager;
import com.wavemaker.runtime.data.dao.WMGenericDao;
import com.wavemaker.runtime.data.dao.query.types.wmql.WMQLDefaultTypeHelper;
import com.wavemaker.runtime.data.regsvc.Widget;
import com.wavemaker.runtime.data.regsvc.service.WidgetService;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * A data service started by {@link DataServiceBeansRegistrar} on a real Postgres, from the properties an app has, run
 * only with {@code -Dwm.test.db=postgres}. The other Postgres tests build their session factory by hand; an app instead
 * goes through the registrar and {@link HibernatePropertiesFactoryBean}, with the dialect name Studio wrote:
 * {@code org.hibernate.dialect.PostgreSQLDialect}, which Studio has written for a Postgres database since 2014
 * (PostgresDetails), or a versioned name an app may have been given by hand before the upgrade, which Hibernate 7
 * removed. Every one of them has to start the service, on Hibernate's PostgreSQLDialect. (Studio never wrote
 * WaveMaker's WMPostgresSQLDialect into an app.)
 */
@EnabledIfSystemProperty(named = "wm.test.db", matches = "postgres")
class DataServiceBeansRegistrarPostgresIntegrationTest {

    private static PostgreSQLContainer postgres;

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
    static void startPostgres() {
        // Testcontainers' Ryuk stops it with the JVM.
        postgres = new PostgreSQLContainer("postgres:16-alpine")
            .withDatabaseName("registrar_test")
            .withUsername("runtimedb")
            .withPassword("runtimedb");
        postgres.start();
    }

    @AfterEach
    void closeContextAndDropDatabase() throws SQLException {
        if (context != null) {
            context.close();
        }
        if (databaseName != null) {
            execute("DROP DATABASE IF EXISTS \"" + databaseName + "\"");
        }
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {
        // What Studio writes for a Postgres database.
        "org.hibernate.dialect.PostgreSQLDialect",
        // Versioned names Hibernate 7 no longer has.
        "org.hibernate.dialect.PostgreSQL82Dialect",
        "org.hibernate.dialect.PostgreSQL9Dialect",
        "org.hibernate.dialect.PostgreSQL94Dialect",
        "org.hibernate.dialect.PostgreSQL95Dialect",
        "org.hibernate.dialect.PostgreSQL10Dialect"})
    void theServiceStartsOnHibernatesPostgreSqlDialectAndItsGeneratedServiceWorks(String dialect) throws SQLException {
        start(dialect);

        SessionFactoryImplementor sessionFactory = context.getBean("svc1SessionFactory", EntityManagerFactory.class)
            .unwrap(SessionFactoryImplementor.class);
        assertEquals(org.hibernate.dialect.PostgreSQLDialect.class,
            sessionFactory.getJdbcServices().getDialect().getClass());
        assertInstanceOf(WMQLDefaultTypeHelper.class, context.getBean("svc1WMQLTypeHelper"));

        // The generated service, through the registrar's transaction manager, template and DAO; Widget's id is an
        // IDENTITY column, so this also reads a generated id back.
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
        execute("CREATE DATABASE \"" + databaseName + "\"");

        Map<String, Object> props = new HashMap<>();
        props.put("db.svc1.url", jdbcUrl(databaseName));
        props.put("db.svc1.driverClass", "org.postgresql.Driver");
        props.put("db.svc1.username", postgres.getUsername());
        props.put("db.svc1.password", postgres.getPassword());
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
        return "jdbc:postgresql://" + postgres.getHost() + ":" + postgres.getMappedPort(5432) + "/" + database;
    }

    private static void execute(String sql) throws SQLException {
        try (Connection connection = DriverManager.getConnection(jdbcUrl("registrar_test"), postgres.getUsername(),
                postgres.getPassword());
             Statement statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }
}
