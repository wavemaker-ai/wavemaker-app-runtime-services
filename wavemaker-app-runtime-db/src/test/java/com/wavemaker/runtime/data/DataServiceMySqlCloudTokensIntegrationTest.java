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

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.mockito.Mockito;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.MapPropertySource;
import org.testcontainers.mysql.MySQLContainer;

import com.wavemaker.runtime.commons.file.manager.ExportedFileManager;
import com.wavemaker.runtime.core.props.AppPropertySourcesPlaceHolderConfigurer;
import com.wavemaker.runtime.data.regsvc.Widget;
import com.wavemaker.runtime.data.regsvc.service.WidgetService;
import com.wavemaker.runtime.data.support.MySqlDriver;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * A WaveMaker cloud MySQL app: its connection properties hold the {WM_CLOUD_MYSQL_HOST}, {WM_CLOUD_MYSQL_USER_NAME}
 * and {WM_CLOUD_MYSQL_PASSWORD} tokens, which the app's placeholder configurer ({@link AppPropertySourcesPlaceHolderConfigurer})
 * resolves through the {@link com.wavemaker.runtime.data.props.MySqlCloudTokenResolver} bean of
 * {@link DataServiceAutoConfiguration}, from the {@code wm.mysqlCloud*} properties. Run only with
 * {@code -Dwm.test.db=mysql}: the data service has to connect to a real MySQL through them.
 */
@EnabledIfSystemProperty(named = "wm.test.db", matches = "mysql")
class DataServiceMySqlCloudTokensIntegrationTest {

    private static MySQLContainer mysql;

    private AnnotationConfigApplicationContext context;
    private String databaseName;

    @Configuration
    static class Infra {
        @Bean
        static AppPropertySourcesPlaceHolderConfigurer placeholders() {
            return new AppPropertySourcesPlaceHolderConfigurer();
        }

        @Bean
        ExportedFileManager exportedFileManager() {
            return Mockito.mock(ExportedFileManager.class);
        }
    }

    @BeforeAll
    static void startMySql() {
        mysql = new MySQLContainer("mysql:8.4")
            .withDatabaseName("cloud_test")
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

    @Test
    void aDataServiceConnectsToTheCloudMySqlTheTokensStandFor() throws SQLException {
        databaseName = "cloud_" + UUID.randomUUID().toString().replace("-", "");
        execute("CREATE DATABASE `" + databaseName + "`");

        Map<String, Object> props = new HashMap<>();
        // As Studio writes it for the cloud MySQL: the host token with the default port after it, which the resolver
        // replaces too, with the cloud MySQL's own.
        props.put("db.svc1.url", MySqlDriver.current().url("{WM_CLOUD_MYSQL_HOST}", 3306, databaseName));
        props.put("db.svc1.username", "{WM_CLOUD_MYSQL_USER_NAME}");
        props.put("db.svc1.password", "{WM_CLOUD_MYSQL_PASSWORD}");
        props.put("wm.mysqlCloudHost", mysql.getHost() + ":" + mysql.getMappedPort(3306));
        props.put("wm.mysqlCloudUsername", mysql.getUsername());
        props.put("wm.mysqlCloudPassword", mysql.getPassword());
        props.put("db.svc1.driverClass", MySqlDriver.current().driverClass());
        props.put("db.svc1.maxPoolSize", "3");
        props.put("db.svc1.minPoolSize", "1");
        props.put("db.svc1.maxPageSize", "100");
        props.put("db.svc1.transactionTimeout", "30");
        props.put("db.svc1.dataSourceType", "WM_MANAGED_DATASOURCE");
        props.put("db.svc1.jndiName", "");
        props.put("db.svc1.dialect", "org.hibernate.dialect.MySQLDialect");
        props.put("db.svc1.hbm2ddl", "create");
        props.put("db.svc1.packages", "com.wavemaker.runtime.data.regsvc");

        context = new AnnotationConfigApplicationContext();
        context.getEnvironment().getPropertySources().addFirst(new MapPropertySource("test", props));
        context.register(Infra.class, DataServiceAutoConfiguration.class, DataServiceBeansRegistrar.class);
        context.refresh();

        WidgetService service = context.getBean(WidgetService.class);
        Widget widget = new Widget();
        widget.setName("w1");
        Widget created = service.create(widget);
        assertNotNull(created.getId());
        assertEquals("w1", service.get(created.getId()).getName());
    }

    private static void execute(String sql) throws SQLException {
        try (Connection connection = DriverManager.getConnection(
                MySqlDriver.current().url(mysql.getHost(), mysql.getMappedPort(3306), "cloud_test"),
                mysql.getUsername(), mysql.getPassword());
             Statement statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }
}
