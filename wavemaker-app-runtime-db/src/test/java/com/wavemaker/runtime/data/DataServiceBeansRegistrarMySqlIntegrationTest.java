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
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;

import jakarta.persistence.EntityManager;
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
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.orm.jpa.persistenceunit.PersistenceManagedTypes;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import org.testcontainers.mysql.MySQLContainer;

import com.wavemaker.runtime.commons.file.manager.ExportedFileManager;
import com.wavemaker.runtime.data.dao.WMGenericDao;
import com.wavemaker.runtime.data.dao.query.types.wmql.WMQLDefaultTypeHelper;
import com.wavemaker.runtime.data.dialect.GTMDialect;
import com.wavemaker.runtime.data.dialect.MySQLDialect;
import com.wavemaker.runtime.data.regsvc.Widget;
import com.wavemaker.runtime.data.regsvc.service.WidgetService;
import com.wavemaker.runtime.data.support.MySqlDriver;
import com.wavemaker.runtime.data.support.entity.TypedRecord;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A data service started by {@link DataServiceBeansRegistrar} on a real MySQL, from the properties an app has, run only
 * with {@code -Dwm.test.db=mysql}. The other MySQL tests build their session factory by hand with Hibernate's
 * MySQLDialect; an app instead goes through the registrar and {@link HibernatePropertiesFactoryBean}, with the dialect
 * name Studio wrote: {@code org.hibernate.dialect.MySQLDialect} today (MySqlDetails), or a versioned name Hibernate 7
 * removed in an app made before the upgrade. Every one of them has to start the service, on Hibernate's MySQLDialect.
 * An app older still may name WaveMaker's own MySQLDialect, or GTMDialect built on it, which has to start too, on that
 * dialect, with the MySQL TIMESTAMP columns that dialect maps a timestamp to.
 */
@EnabledIfSystemProperty(named = "wm.test.db", matches = "mysql")
class DataServiceBeansRegistrarMySqlIntegrationTest {

    private static MySQLContainer mysql;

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
    static void startMySql() {
        // As root, which may create and drop the database of each test. Testcontainers' Ryuk stops it with the JVM.
        mysql = new MySQLContainer("mysql:8.4")
            .withDatabaseName("registrar_test")
            .withUsername("root")
            .withPassword("runtimedb");
        mysql.start();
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

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {
        // What Studio writes for a MySQL database today.
        "org.hibernate.dialect.MySQLDialect",
        // Names an app made before the upgrade may hold; Hibernate 7 no longer has these classes.
        "org.hibernate.dialect.MySQL5Dialect",
        "org.hibernate.dialect.MySQL55Dialect",
        "org.hibernate.dialect.MySQL57Dialect",
        "org.hibernate.dialect.MySQL8Dialect",
        "org.hibernate.dialect.MySQL5InnoDBDialect",
        "org.hibernate.dialect.MySQL57InnoDBDialect",
        "org.hibernate.dialect.MySQLInnoDBDialect",
        "org.hibernate.dialect.MySQLMyISAMDialect"})
    void theServiceStartsOnHibernatesMySqlDialectAndItsGeneratedServiceWorks(String dialect) throws SQLException {
        start(dialect);

        SessionFactoryImplementor sessionFactory = context.getBean("svc1SessionFactory", EntityManagerFactory.class)
            .unwrap(SessionFactoryImplementor.class);
        assertEquals(org.hibernate.dialect.MySQLDialect.class, sessionFactory.getJdbcServices().getDialect().getClass());
        assertInstanceOf(WMQLDefaultTypeHelper.class, context.getBean("svc1WMQLTypeHelper"));

        // The generated service, through the registrar's transaction manager, template and DAO.
        WidgetService service = context.getBean(WidgetService.class);
        Widget widget = new Widget();
        widget.setName("w1");
        Widget created = service.create(widget);
        assertNotNull(created.getId());
        assertEquals("w1", service.get(created.getId()).getName());
        assertEquals(1, context.getBean("svc1.WidgetDao", WMGenericDao.class).count());
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(classes = {MySQLDialect.class, GTMDialect.class})
    void anOlderAppNamingAWaveMakerMySqlDialectStartsOnItAndKeepsItsUuidFunction(Class<?> dialect)
        throws SQLException {
        // Studio wrote WaveMaker's own dialect into MySQL apps before it wrote Hibernate's (MySqlDetails, May 2025),
        // and nothing rewrites it, so an older app still names it. HibernatePropertiesFactoryBean leaves it as is.
        start(dialect.getName());

        EntityManagerFactory entityManagerFactory = context.getBean("svc1SessionFactory", EntityManagerFactory.class);
        assertEquals(dialect,
            entityManagerFactory.unwrap(SessionFactoryImplementor.class).getJdbcServices().getDialect().getClass());

        WidgetService service = context.getBean(WidgetService.class);
        Widget widget = new Widget();
        widget.setName("w1");
        Widget created = service.create(widget);
        assertEquals("w1", service.get(created.getId()).getName());

        // The uuid() HQL function the dialect registers.
        EntityManager entityManager = entityManagerFactory.createEntityManager();
        try {
            String uuid = entityManager.createQuery("select uuid() from Widget w", String.class).getSingleResult();
            assertTrue(uuid.matches("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}"), uuid);
        } finally {
            entityManager.close();
        }
    }

    /*
     * WaveMaker's MySQLDialect maps a timestamp to MySQL's TIMESTAMP, where Hibernate's makes a datetime(6) (see
     * WMGenericDaoImplMySqlIntegrationTest): whole seconds, and only years 1970 to 2038. An app on it whose tables
     * hbm2ddl creates gets these columns, and so these limits.
     */

    @ParameterizedTest(name = "{0}")
    @ValueSource(classes = {MySQLDialect.class, GTMDialect.class})
    void underAWaveMakerMySqlDialectATimestampColumnIsAMySqlTimestamp(Class<?> dialect) throws SQLException {
        EntityManagerFactory entityManagerFactory = typedRecordEntityManagerFactory(dialect);
        try {
            Map<String, String> types = columnTypes("TypedRecord");
            assertEquals("timestamp", types.get("moment"), String.valueOf(types));
            assertEquals("timestamp", types.get("stamp"), String.valueOf(types));
        } finally {
            entityManagerFactory.close();
        }
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(classes = {MySQLDialect.class, GTMDialect.class})
    void underAWaveMakerMySqlDialectADateTimeLosesItsFractionOfASecond(Class<?> dialect) throws SQLException {
        EntityManagerFactory entityManagerFactory = typedRecordEntityManagerFactory(dialect);
        try {
            TypedRecord record = new TypedRecord();
            record.setMoment(LocalDateTime.of(2024, 6, 1, 12, 30, 45, 123_456_000));
            Long id = persist(entityManagerFactory, record);

            EntityManager entityManager = entityManagerFactory.createEntityManager();
            try {
                // MySQL rounds to the column's whole seconds.
                assertEquals(LocalDateTime.of(2024, 6, 1, 12, 30, 45),
                    entityManager.find(TypedRecord.class, id).getMoment());
            } finally {
                entityManager.close();
            }
        } finally {
            entityManagerFactory.close();
        }
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(classes = {MySQLDialect.class, GTMDialect.class})
    void underAWaveMakerMySqlDialectADateTimeAfter2038IsRejected(Class<?> dialect) throws SQLException {
        EntityManagerFactory entityManagerFactory = typedRecordEntityManagerFactory(dialect);
        try {
            TypedRecord record = new TypedRecord();
            record.setMoment(LocalDateTime.of(2040, 1, 1, 12, 0));

            // MySQL's strict mode refuses a TIMESTAMP out of its range, where a datetime(6) would take it.
            RuntimeException exception = assertThrows(RuntimeException.class,
                () -> persist(entityManagerFactory, record));
            assertTrue(rootMessage(exception).contains("Incorrect datetime value"), rootMessage(exception));
        } finally {
            entityManagerFactory.close();
        }
    }

    /** TypedRecord's table, created by hbm2ddl under {@code dialect} in a database of its own. */
    private EntityManagerFactory typedRecordEntityManagerFactory(Class<?> dialect) throws SQLException {
        databaseName = "dialect_" + UUID.randomUUID().toString().replace("-", "");
        execute("CREATE DATABASE `" + databaseName + "`");

        LocalContainerEntityManagerFactoryBean factoryBean = new LocalContainerEntityManagerFactoryBean();
        factoryBean.setDataSource(MySqlDriver.current().dataSource(jdbcUrl(databaseName), mysql.getUsername(),
            mysql.getPassword()));
        factoryBean.setManagedTypes(PersistenceManagedTypes.of(TypedRecord.class.getName()));
        factoryBean.setJpaVendorAdapter(new HibernateJpaVendorAdapter());
        Properties properties = new Properties();
        properties.setProperty("hibernate.dialect", dialect.getName());
        properties.setProperty("hibernate.hbm2ddl.auto", "create");
        factoryBean.setJpaProperties(properties);
        factoryBean.afterPropertiesSet();
        return factoryBean.getObject();
    }

    private static Long persist(EntityManagerFactory entityManagerFactory, TypedRecord record) {
        EntityManager entityManager = entityManagerFactory.createEntityManager();
        try {
            entityManager.getTransaction().begin();
            entityManager.persist(record);
            entityManager.getTransaction().commit();
            return record.getId();
        } finally {
            if (entityManager.getTransaction().isActive()) {
                entityManager.getTransaction().rollback();
            }
            entityManager.close();
        }
    }

    private Map<String, String> columnTypes(String table) throws SQLException {
        Map<String, String> types = new HashMap<>();
        try (Connection connection = DriverManager.getConnection(jdbcUrl(databaseName), mysql.getUsername(),
                mysql.getPassword());
             Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery("select COLUMN_NAME, COLUMN_TYPE from information_schema.COLUMNS "
                 + "where TABLE_SCHEMA = database() and TABLE_NAME = '" + table + "'")) {
            while (resultSet.next()) {
                types.put(resultSet.getString(1), resultSet.getString(2));
            }
        }
        return types;
    }

    private static String rootMessage(Throwable thrown) {
        Throwable root = thrown;
        while (root.getCause() != null) {
            root = root.getCause();
        }
        return String.valueOf(root.getMessage());
    }

    private void start(String dialect) throws SQLException {
        databaseName = "registrar_" + UUID.randomUUID().toString().replace("-", "");
        execute("CREATE DATABASE `" + databaseName + "`");

        Map<String, Object> props = new HashMap<>();
        // The driver and URL of the app: MariaDB Connector/J and jdbc:mariadb:// as Studio generates them since
        // WMS-22998, or Connector/J for an older app (-Dwm.test.mysql.driver, see MySqlDriver).
        props.put("db.svc1.url", jdbcUrl(databaseName));
        props.put("db.svc1.driverClass", MySqlDriver.current().driverClass());
        props.put("db.svc1.username", mysql.getUsername());
        props.put("db.svc1.password", mysql.getPassword());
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
        return MySqlDriver.current().url(mysql.getHost(), mysql.getMappedPort(3306), database);
    }

    private static void execute(String sql) throws SQLException {
        try (Connection connection = DriverManager.getConnection(jdbcUrl("registrar_test"), mysql.getUsername(),
                mysql.getPassword());
             Statement statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }
}
