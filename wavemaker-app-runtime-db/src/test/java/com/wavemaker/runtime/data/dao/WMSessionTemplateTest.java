package com.wavemaker.runtime.data.dao;

import java.sql.Connection;
import java.sql.Statement;
import java.util.Properties;
import java.util.function.BiConsumer;

import javax.sql.DataSource;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.InvalidDataAccessApiUsageException;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import org.springframework.transaction.support.TransactionTemplate;

import com.wavemaker.runtime.data.regsvc.AutoWidget;
import com.wavemaker.runtime.data.regsvc.Widget;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The write guard and the transaction handling of {@link WMSessionTemplate}.
 */
public class WMSessionTemplateTest {

    private DataSource dataSource;
    private LocalContainerEntityManagerFactoryBean entityManagerFactory;
    private WMSessionTemplate template;
    private TransactionTemplate transaction;

    @BeforeEach
    public void setUp() {
        dataSource = new DriverManagerDataSource("jdbc:hsqldb:mem:sessiontemplate" + System.nanoTime(), "SA", "");
        entityManagerFactory = new LocalContainerEntityManagerFactoryBean();
        entityManagerFactory.setDataSource(dataSource);
        entityManagerFactory.setPackagesToScan("com.wavemaker.runtime.data.regsvc");
        entityManagerFactory.setJpaVendorAdapter(new HibernateJpaVendorAdapter());
        Properties properties = new Properties();
        properties.setProperty("hibernate.dialect", "org.hibernate.dialect.HSQLDialect");
        properties.setProperty("hibernate.hbm2ddl.auto", "create");
        entityManagerFactory.setJpaProperties(properties);
        entityManagerFactory.afterPropertiesSet();

        template = new WMSessionTemplate(entityManagerFactory.getObject());
        transaction = new TransactionTemplate(new JpaTransactionManager(entityManagerFactory.getObject()));
    }

    @AfterEach
    public void tearDown() {
        entityManagerFactory.destroy();
    }

    @Test
    public void aWriteWithoutATransactionIsRefused() {
        Widget widget = new Widget();
        widget.setName("noTransaction");
        assertThrows(InvalidDataAccessApiUsageException.class, () -> template.save(widget));
        assertThrows(InvalidDataAccessApiUsageException.class, () -> template.update(widget));
        assertThrows(InvalidDataAccessApiUsageException.class, () -> template.delete(widget));
        assertEquals(0L, count("Widget"));
    }

    @Test
    public void aWriteThroughTheTemplateOfAnotherFactoryIsRefusedInThisTransaction() {
        LocalContainerEntityManagerFactoryBean other = otherFactory();
        try {
            WMSessionTemplate otherTemplate = new WMSessionTemplate(other.getObject());
            Widget widget = new Widget();
            widget.setName("other");
            // the transaction is the one of the first factory, so the other template has none: no flush is needed to see it
            assertThrows(InvalidDataAccessApiUsageException.class,
                () -> transaction.executeWithoutResult(status -> otherTemplate.save(widget)));
        } finally {
            other.destroy();
        }
    }

    @Test
    public void aDeleteAfterAReadThroughTheTemplateOfAnotherFactoryIsRefusedInThisTransaction() {
        assertAWriteAfterAReadThroughAnotherFactoryIsRefused(WMSessionTemplate::delete);
    }

    @Test
    public void aSaveAfterAReadThroughTheTemplateOfAnotherFactoryIsRefusedInThisTransaction() {
        assertAWriteAfterAReadThroughAnotherFactoryIsRefused((otherTemplate, read) -> {
            AutoWidget widget = new AutoWidget();
            widget.setName("new");
            otherTemplate.save(widget);
        });
    }

    /** The read binds a session of the other factory to this transaction, which must not count as a transaction of that factory. */
    private void assertAWriteAfterAReadThroughAnotherFactoryIsRefused(BiConsumer<WMSessionTemplate, AutoWidget> write) {
        LocalContainerEntityManagerFactoryBean other = otherFactory();
        try {
            WMSessionTemplate otherTemplate = new WMSessionTemplate(other.getObject());
            new TransactionTemplate(new JpaTransactionManager(other.getObject())).executeWithoutResult(status -> {
                AutoWidget widget = new AutoWidget();
                widget.setName("existing");
                otherTemplate.save(widget);
            });
            // no flush after the write: without the guard it would be lost and the call would succeed
            assertThrows(InvalidDataAccessApiUsageException.class, () -> transaction.executeWithoutResult(status -> {
                AutoWidget read = otherTemplate.execute(session -> session.createQuery("from AutoWidget", AutoWidget.class).getSingleResult());
                write.accept(otherTemplate, read);
            }));
        } finally {
            other.destroy();
        }
    }

    private static LocalContainerEntityManagerFactoryBean otherFactory() {
        LocalContainerEntityManagerFactoryBean other = new LocalContainerEntityManagerFactoryBean();
        other.setDataSource(new DriverManagerDataSource("jdbc:hsqldb:mem:othertemplate" + System.nanoTime(), "SA", ""));
        other.setPackagesToScan("com.wavemaker.runtime.data.regsvc");
        other.setJpaVendorAdapter(new HibernateJpaVendorAdapter());
        Properties properties = new Properties();
        properties.setProperty("hibernate.dialect", "org.hibernate.dialect.HSQLDialect");
        properties.setProperty("hibernate.hbm2ddl.auto", "create");
        other.setJpaProperties(properties);
        other.afterPropertiesSet();
        return other;
    }

    @Test
    public void aReadWithoutATransactionWorks() {
        assertEquals(0L, count("Widget"));
    }

    @Test
    public void aWriteInAReadOnlyTransactionIsRefused() {
        transaction.setReadOnly(true);
        assertThrows(InvalidDataAccessApiUsageException.class, () -> transaction.executeWithoutResult(status -> {
            AutoWidget widget = new AutoWidget();
            widget.setName("read only");
            template.save(widget);
        }));
        assertEquals(0L, count("AutoWidget"));
    }

    @Test
    public void aWriteInATransactionIsCommitted() {
        Widget widget = new Widget();
        widget.setName("committed");
        transaction.executeWithoutResult(status -> template.save(widget));
        assertEquals(1L, count("Widget"));
    }

    @Test
    public void aRuntimeExceptionRollsTheTransactionBack() {
        assertThrows(IllegalStateException.class, () -> transaction.executeWithoutResult(status -> {
            Widget widget = new Widget();
            widget.setName("rolled back");
            template.save(widget);
            template.flush();
            throw new IllegalStateException("fail");
        }));
        assertEquals(0L, count("Widget"));
    }

    @Test
    public void aCommitTimeConstraintViolationIsASpringDataAccessException() throws Exception {
        try (Connection connection = dataSource.getConnection();
             Statement statement = connection.createStatement()) {
            statement.execute("alter table AutoWidget add constraint auto_widget_name_unique unique (name)");
        }
        // the ids come from a sequence, so the inserts wait for the flush at commit
        DataAccessException failure = assertThrows(DataAccessException.class, () -> transaction.executeWithoutResult(status -> {
            for (int i = 0; i < 2; i++) {
                AutoWidget widget = new AutoWidget();
                widget.setName("same");
                template.save(widget);
            }
        }));
        assertTrue(failure instanceof DataIntegrityViolationException, "was " + failure);
    }

    private long count(String entity) {
        return ((Number) template.execute(session -> session.createQuery("select count(*) from " + entity).getSingleResult())).longValue();
    }
}
