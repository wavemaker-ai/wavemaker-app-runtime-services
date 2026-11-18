/*******************************************************************************
 * Copyright (C) 2025-2026 WaveMaker, Inc. All Rights Reserved.
 *
 * This software is the confidential and proprietary information of WaveMaker, Inc.
 * You shall not disclose such Confidential Information and shall use it only in accordance with the
 * terms of the source code license agreement you entered into with WaveMaker, Inc.
 ******************************************************************************/
package com.wavemaker.runtime.data;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import jakarta.persistence.EntityManagerFactory;

import org.hibernate.engine.spi.SessionFactoryImplementor;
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
import org.springframework.data.domain.PageRequest;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.mysql.MySQLContainer;

import com.wavemaker.runtime.commons.file.manager.ExportedFileManager;
import com.wavemaker.runtime.data.dao.query.WMQueryExecutor;
import com.wavemaker.runtime.data.model.queries.QueryType;
import com.wavemaker.runtime.data.model.queries.RuntimeQuery;
import com.wavemaker.runtime.data.regsvc.Widget;
import com.wavemaker.runtime.data.regsvc.service.WidgetService;
import com.wavemaker.runtime.data.support.MySqlDriver;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * A data service started by {@link DataServiceBeansRegistrar} on MySQL servers set up differently from the MySQL 8.4
 * defaults the other tests use, as customers' servers are; run only with {@code -Dwm.test.db=mysql}. On each the
 * generated service has to work, and a native query has to work as it would on that server. Every test states the
 * correct behaviour, so a failing test is a bug to fix.
 */
@EnabledIfSystemProperty(named = "wm.test.db", matches = "mysql")
class DataServiceMySqlServerSetupsIntegrationTest {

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

    static Arguments[] setups() {
        return new Arguments[]{
            // The oldest MySQL line Hibernate 7 supports, still widely deployed.
            Arguments.of("MySQL 8.0", "mysql:8.0", new String[0]),
            // Table names stored and compared in lower case, the default on Windows and macOS and a common setting
            // elsewhere: a native query may name a table in any case.
            Arguments.of("lower_case_table_names=1", "mysql:8.4", new String[]{"--lower-case-table-names=1"}),
            // No strict mode, as servers upgraded from MySQL 5.6 often keep.
            Arguments.of("sql_mode empty", "mysql:8.4", new String[]{"--sql-mode="}),
            // ANSI_QUOTES: a double-quoted name is an identifier, not a string.
            Arguments.of("sql_mode ANSI_QUOTES", "mysql:8.4",
                new String[]{"--sql-mode=ANSI_QUOTES,STRICT_TRANS_TABLES,ONLY_FULL_GROUP_BY"})};
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("setups")
    void theGeneratedServiceAndANativeQueryWork(String name, String image, String[] serverOptions) {
        try (MySQLContainer mysql = new MySQLContainer(image)
                .withDatabaseName("setup_test")
                .withUsername("root")
                .withPassword("runtimedb")) {
            if (serverOptions.length > 0) {
                mysql.withCommand(serverOptions);
            }
            mysql.start();

            try (AnnotationConfigApplicationContext context = start(mysql)) {
                assertEquals(org.hibernate.dialect.MySQLDialect.class, context.getBean("svc1SessionFactory",
                    EntityManagerFactory.class).unwrap(SessionFactoryImplementor.class).getJdbcServices().getDialect()
                    .getClass());

                WidgetService service = context.getBean(WidgetService.class);
                Widget widget = new Widget();
                widget.setName("w1");
                Widget created = service.create(widget);
                assertNotNull(created.getId());
                assertEquals("w1", service.get(created.getId()).getName());

                // A native query as a developer writes one: the entity's table, in the entity's own case.
                assertEquals(List.of(Map.of("name", "w1")), nativeQuery(context,
                    "select name as name from Widget where id = " + created.getId()));
                if (serverOptions.length > 0 && serverOptions[0].startsWith("--lower-case-table-names")) {
                    assertEquals(List.of(Map.of("name", "w1")), nativeQuery(context,
                        "select name as name from WIDGET where id = " + created.getId()));
                }
            }
        }
    }

    private static List<Object> nativeQuery(AnnotationConfigApplicationContext context, String sql) {
        WMQueryExecutor executor = context.getBean("svc1WMQueryExecutor", WMQueryExecutor.class);
        TransactionTemplate transaction = new TransactionTemplate(
            context.getBean("svc1TransactionManager", PlatformTransactionManager.class));
        return transaction.execute(status -> executor.executeRuntimeQuery(
            new RuntimeQuery(sql, true, QueryType.SELECT, List.of()), PageRequest.of(0, 10)).getContent());
    }

    private static AnnotationConfigApplicationContext start(MySQLContainer mysql) {
        Map<String, Object> props = new HashMap<>();
        props.put("db.svc1.url", MySqlDriver.current().url(mysql.getHost(), mysql.getMappedPort(3306), "setup_test"));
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
        props.put("db.svc1.hbm2ddl", "create");
        props.put("db.svc1.packages", "com.wavemaker.runtime.data.regsvc");

        AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext();
        context.getEnvironment().getPropertySources().addFirst(new MapPropertySource("test", props));
        context.register(Infra.class, DataServiceAutoConfiguration.class, DataServiceBeansRegistrar.class);
        context.refresh();
        return context;
    }
}
