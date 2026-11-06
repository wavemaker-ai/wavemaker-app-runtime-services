package com.wavemaker.runtime.data;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import javax.sql.DataSource;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.support.PropertySourcesPlaceholderConfigurer;
import org.springframework.core.env.MapPropertySource;

import com.wavemaker.runtime.commons.file.manager.ExportedFileManager;
import com.wavemaker.runtime.data.dao.WMGenericDao;
import com.wavemaker.runtime.data.dao.WMSessionTemplate;
import com.wavemaker.runtime.data.dao.query.types.wmql.WMQLDefaultTypeHelper;
import com.wavemaker.runtime.data.dao.query.types.wmql.WMQLSqlServerTypeHelper;
import com.wavemaker.runtime.data.dao.query.types.wmql.WMQLTypeHelper;
import com.wavemaker.runtime.data.regsvc.AutoWidget;
import com.wavemaker.runtime.data.regsvc.SequenceWidget;
import com.wavemaker.runtime.data.regsvc.StudioSequenceWidget;
import com.wavemaker.runtime.data.regsvc.Widget;
import com.wavemaker.runtime.data.regsvc.service.WidgetService;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class DataServiceBeansRegistrarTest {

    private AnnotationConfigApplicationContext context;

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

    @AfterEach
    public void tearDown() {
        if (context != null) {
            context.close();
        }
    }

    @Test
    public void registersTheBeansOfADataService() {
        start(Map.of());
        for (String name : new String[]{"svc1HikariConfig", "svc1WMManagedDataSource", "svc1DataSource", "svc1HibernateProperties",
            "svc1EntityInterceptor", "svc1SessionFactory", "svc1TransactionManager", "svc1Template", "svc1WMQLTypeHelper",
            "svc1WMQueryExecutor", "svc1WMProcedureExecutor", "svc1NativeQueryExecutor", "svc1HqlQueryExecutor",
            "svc1PageableHandlerMethodResolver", "svc1.WidgetDao", "svc1.WidgetService"}) {
            assertTrue(context.containsBean(name), "missing bean " + name);
        }
        assertFalse(context.containsBean("svc1HistorySessionFactory"), "no temporal entities, so no history beans");
        assertTrue(context.getBean("svc1WMQLTypeHelper") instanceof WMQLDefaultTypeHelper);
    }

    @Test
    public void generatedServiceWorksEndToEnd() {
        start(Map.of());
        WidgetService service = context.getBean(WidgetService.class);
        Widget widget = new Widget();
        widget.setName("w1");
        Widget created = service.create(widget);
        assertNotNull(created.getId());
        assertEquals("w1", service.get(created.getId()).getName());
        assertEquals(1, context.getBean("svc1.WidgetDao", WMGenericDao.class).count());
        assertNotNull(context.getBean("svc1Template", WMSessionTemplate.class));
    }

    @Test
    public void usesTheSqlServerTypeHelperForSqlServer() {
        start(Map.of("db.svc1.dbType", "SQLServer"));
        assertTrue(context.getBean("svc1WMQLTypeHelper", WMQLTypeHelper.class) instanceof WMQLSqlServerTypeHelper);
    }

    @Test
    public void anAutoAndASequenceEntityShareTheHibernateSequenceOfHibernate5() throws Exception {
        start(Map.of());
        List<String> sequences = sequenceNames();
        assertTrue(sequences.contains("HIBERNATE_SEQUENCE"), "sequences: " + sequences);
        assertFalse(sequences.stream().anyMatch(name -> name.equalsIgnoreCase("AutoWidget_SEQ")), "sequences: " + sequences);
        assertFalse(sequences.stream().anyMatch(name -> name.equalsIgnoreCase("SequenceWidget_SEQ")), "sequences: " + sequences);

        WMSessionTemplate template = context.getBean("svc1Template", WMSessionTemplate.class);
        AutoWidget auto = new AutoWidget();
        auto.setName("a");
        template.save(auto);
        SequenceWidget sequence = new SequenceWidget();
        sequence.setName("s");
        template.save(sequence);
        assertNotNull(auto.getId());
        assertNotNull(sequence.getId());
        assertEquals(1, Math.abs(sequence.getId() - auto.getId()), "one counter serves both entities");
    }

    @Test
    public void anEntityAsStudioGeneratesItKeepsItsOwnNamedSequence() throws Exception {
        start(Map.of());
        List<String> sequences = sequenceNames();
        assertTrue(sequences.contains("STUDIO_WIDGET_SEQ"), "sequences: " + sequences);
        assertEquals("1", sequenceStep("STUDIO_WIDGET_SEQ"), "the allocation size of 1 is the step of the sequence");

        WMSessionTemplate template = context.getBean("svc1Template", WMSessionTemplate.class);
        StudioSequenceWidget first = new StudioSequenceWidget();
        first.setName("a");
        template.save(first);
        StudioSequenceWidget second = new StudioSequenceWidget();
        second.setName("b");
        template.save(second);
        assertEquals(1L, first.getId());
        assertEquals(2L, second.getId());

        // the handwritten entities of the other sequence do not take its numbers
        AutoWidget auto = new AutoWidget();
        auto.setName("c");
        template.save(auto);
        assertEquals(1L, auto.getId(), "AUTO counts on hibernate_sequence, on its own");
    }

    private String sequenceStep(String sequenceName) throws Exception {
        try (Connection connection = context.getBean("svc1DataSource", DataSource.class).getConnection();
             Statement statement = connection.createStatement();
             ResultSet rows = statement.executeQuery(
                 "select increment from information_schema.sequences where sequence_name = '" + sequenceName + "'")) {
            assertTrue(rows.next(), "no sequence " + sequenceName);
            return rows.getString(1);
        }
    }

    private List<String> sequenceNames() throws Exception {
        List<String> names = new ArrayList<>();
        try (Connection connection = context.getBean("svc1DataSource", DataSource.class).getConnection();
             Statement statement = connection.createStatement();
             ResultSet rows = statement.executeQuery("select sequence_name from information_schema.sequences")) {
            while (rows.next()) {
                names.add(rows.getString(1));
            }
        }
        return names;
    }

    @Test
    public void keepsABeanTheProjectAlreadyDefines() {
        Map<String, Object> props = new HashMap<>();
        props.put("db.svc1.url", "jdbc:hsqldb:mem:override" + System.nanoTime());
        props.put("db.svc1.driverClass", "org.hsqldb.jdbc.JDBCDriver");
        props.put("db.svc1.username", "SA");
        props.put("db.svc1.password", "");
        props.put("db.svc1.maxPoolSize", "3");
        props.put("db.svc1.minPoolSize", "1");
        props.put("db.svc1.maxPageSize", "100");
        props.put("db.svc1.transactionTimeout", "30");
        props.put("db.svc1.dataSourceType", "WM_MANAGED_DATASOURCE");
        props.put("db.svc1.jndiName", "");
        props.put("db.svc1.dialect", "org.hibernate.dialect.HSQLDialect");
        props.put("db.svc1.hbm2ddl", "create");
        props.put("db.svc1.packages", "com.wavemaker.runtime.data.regsvc");
        context = new AnnotationConfigApplicationContext();
        context.getEnvironment().getPropertySources().addFirst(new MapPropertySource("test", props));
        // as project-user-spring.xml would define them, before the registrar runs
        context.registerBean("svc1WMQLTypeHelper", WMQLTypeHelper.class, WMQLSqlServerTypeHelper::new);
        context.registerBean("svc1.WidgetService", WidgetService.class, WidgetService::new);
        context.register(Infra.class, DataServiceAutoConfiguration.class, DataServiceBeansRegistrar.class);
        context.refresh();
        assertTrue(context.getBean("svc1WMQLTypeHelper") instanceof WMQLSqlServerTypeHelper);
        assertTrue(context.containsBean("svc1Template"), "the other beans are still registered");
    }

    private Map<String, Object> serviceProperties() {
        Map<String, Object> props = new HashMap<>();
        props.put("db.svc1.url", "jdbc:hsqldb:mem:registrar" + System.nanoTime());
        props.put("db.svc1.driverClass", "org.hsqldb.jdbc.JDBCDriver");
        props.put("db.svc1.username", "SA");
        props.put("db.svc1.password", "");
        props.put("db.svc1.maxPoolSize", "3");
        props.put("db.svc1.minPoolSize", "1");
        props.put("db.svc1.maxPageSize", "100");
        props.put("db.svc1.transactionTimeout", "30");
        props.put("db.svc1.dataSourceType", "WM_MANAGED_DATASOURCE");
        props.put("db.svc1.jndiName", "");
        props.put("db.svc1.dialect", "org.hibernate.dialect.HSQLDialect");
        props.put("db.svc1.hbm2ddl", "create");
        props.put("db.svc1.packages", "com.wavemaker.runtime.data.regsvc");
        return props;
    }

    private void start(Map<String, Object> extra) {
        Map<String, Object> props = serviceProperties();
        props.putAll(extra);
        context = new AnnotationConfigApplicationContext();
        context.getEnvironment().getPropertySources().addFirst(new MapPropertySource("test", props));
        context.register(Infra.class, DataServiceAutoConfiguration.class, DataServiceBeansRegistrar.class);
        context.refresh();
    }

    @Test
    public void registersTheCommonBeans() {
        start(Map.of());
        for (String name : new String[]{"mySqlCloudTokenResolver", "dbExceptionResolver", "historyEntitiesFilter",
            "nonHistoryEntitiesFilter", "databaseQueryExecutorFactory", "crudAspectManager", "createMethodInvocationHandler", "updateMethodInvocationHandler",
            "findAllMethodInvocationHandler", "findMethodInvocationHandler", "deleteMethodInvocationHandler"}) {
            assertTrue(context.containsBean(name), "missing bean " + name);
        }
        assertFalse(context.containsBean("querycontroller"), "the preview beans are only for the wm_preview profile");
    }

    @Test
    public void registersThePreviewBeansForThePreviewProfile() {
        Map<String, Object> props = serviceProperties();
        context = new AnnotationConfigApplicationContext();
        context.getEnvironment().setActiveProfiles("wm_preview");
        context.getEnvironment().getPropertySources().addFirst(new MapPropertySource("test", props));
        context.register(Infra.class, DataServiceAutoConfiguration.class, DataServiceBeansRegistrar.class);
        context.refresh();
        assertTrue(context.containsBean("querycontroller"));
        assertTrue(context.containsBean("queryDesignService"));
    }

    @Test
    public void keepsACommonBeanTheProjectDefines() {
        Map<String, Object> props = serviceProperties();
        context = new AnnotationConfigApplicationContext();
        context.getEnvironment().getPropertySources().addFirst(new MapPropertySource("test", props));
        context.registerBean("dbExceptionResolver", String.class, () -> "user-defined");
        context.register(Infra.class, DataServiceAutoConfiguration.class, DataServiceBeansRegistrar.class);
        context.refresh();
        assertEquals("user-defined", context.getBean("dbExceptionResolver"));
    }

    @Test
    public void listsItsConfigurationInAnImportsFile() throws Exception {
        org.springframework.core.io.Resource[] files = new org.springframework.core.io.support.PathMatchingResourcePatternResolver()
            .getResources("classpath*:META-INF/spring/*WMAutoConfiguration.imports");
        assertEquals(1, files.length);
        String content = new String(files[0].getInputStream().readAllBytes());
        assertTrue(content.contains(DataServiceAutoConfiguration.class.getName()));
        assertTrue(content.contains(DataServiceBeansRegistrar.class.getName()));
    }
}
