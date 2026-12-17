/*******************************************************************************
 * Copyright (C) 2025-2026 WaveMaker, Inc. All Rights Reserved.
 *
 * This software is the confidential and proprietary information of WaveMaker, Inc.
 * You shall not disclose such Confidential Information and shall use it only in accordance with the
 * terms of the source code license agreement you entered into with WaveMaker, Inc.
 ******************************************************************************/
package com.wavemaker.runtime.data.dao;

import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.UUID;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityManagerFactory;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToMany;
import jakarta.persistence.Version;

import org.hibernate.cfg.AvailableSettings;
import org.hsqldb.jdbc.JDBCDataSource;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.orm.jpa.persistenceunit.PersistenceManagedTypes;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.DefaultTransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import com.wavemaker.runtime.commons.annotations.WMValueInject;
import com.wavemaker.runtime.commons.variable.Scope;
import com.wavemaker.runtime.commons.variable.VariableType;
import com.wavemaker.runtime.data.dialect.WMHSQLDialect;
import com.wavemaker.runtime.data.interceptors.WMEntityInterceptor;
import com.wavemaker.runtime.data.support.ServerVariables;
import com.wavemaker.runtime.data.support.SqlRecorder;
import com.wavemaker.runtime.data.support.TestSessionTemplate;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * What {@link WMSessionTemplate#update(Object)} writes when the entity itself does not change. Like the update of
 * Hibernate 5, it writes the entity's row every time: the version goes up by one and the UPDATE-scope
 * {@link WMValueInject} columns are applied, also when nothing changed or only the children did. So a save from a stale
 * copy is rejected after another save changed, added or removed a child, although a mappedBy collection is not part
 * of its owner's optimistic lock in Hibernate 7. A child is written only when it changed, and the stored children are
 * loaded in one query. After the flush, the object the caller passed has the new version and the stamped values.
 *
 * <p>Each update is called on a new object with the stored id, the way a REST request reaches the generated service.
 * Its own harness, like WMEntityInterceptorIntegrationTest's, because the interceptor is registered once per factory.
 */
class WMSessionTemplateUpdateWithoutChangesIntegrationTest {

    private static EntityManagerFactory entityManagerFactory;
    private static TestSessionTemplate template;
    private static JpaTransactionManager transactionManager;
    private static SqlRecorder sqlRecorder;

    private static String currentUser;

    private TransactionStatus transactionStatus;

    @BeforeAll
    static void buildFactoryWithInterceptor() {
        JDBCDataSource dataSource = new JDBCDataSource();
        dataSource.setUrl("jdbc:hsqldb:mem:testdb" + UUID.randomUUID().toString().replace("-", ""));
        dataSource.setUser("sa");
        dataSource.setPassword("");

        LocalContainerEntityManagerFactoryBean factoryBean = new LocalContainerEntityManagerFactoryBean();
        factoryBean.setDataSource(dataSource);
        factoryBean.setManagedTypes(PersistenceManagedTypes.of(VersionedParent.class.getName(), VersionedChild.class.getName(),
            PlainParent.class.getName(), PlainChild.class.getName()));
        factoryBean.setJpaVendorAdapter(new HibernateJpaVendorAdapter());
        Properties properties = new Properties();
        properties.setProperty("hibernate.dialect", WMHSQLDialect.class.getName());
        properties.setProperty("hibernate.hbm2ddl.auto", "create-drop");
        factoryBean.setJpaProperties(properties);
        sqlRecorder = new SqlRecorder();
        factoryBean.getJpaPropertyMap().put("hibernate.session_factory.interceptor", new WMEntityInterceptor());
        factoryBean.getJpaPropertyMap().put(AvailableSettings.STATEMENT_INSPECTOR, sqlRecorder);
        factoryBean.afterPropertiesSet();

        entityManagerFactory = factoryBean.getObject();
        template = new TestSessionTemplate(entityManagerFactory);
        transactionManager = new JpaTransactionManager(entityManagerFactory);
    }

    @AfterAll
    static void closeFactory() {
        if (entityManagerFactory != null) {
            entityManagerFactory.close();
        }
    }

    @BeforeEach
    void beginTransaction() {
        currentUser = "alice";
        ServerVariables.use(variableName -> "currentUser".equals(variableName) ? currentUser : null);
        transactionStatus = transactionManager.getTransaction(new DefaultTransactionDefinition(TransactionDefinition.PROPAGATION_REQUIRED));
    }

    @AfterEach
    void rollbackTransaction() {
        if (!transactionStatus.isCompleted()) {
            transactionManager.rollback(transactionStatus);
        }
        ServerVariables.reset();
    }

    // ---- The record alone ----

    @Test
    void anUpdateWithNoChangesStillWritesTheRowRaisesTheVersionAndStampsTheUpdateScopedColumns() {
        VersionedParent stored = insertVersionedParent("order", 0);

        currentUser = "bob";
        update(copyOf(stored));

        assertEquals(1, updateStatements("VersionedParent").size());
        assertArrayEquals(new Object[]{1, "bob", "bob"}, storedParentColumns("VersionedParent", stored.getId()));
    }

    @Test
    void anUpdateWithAChangeWritesTheRowOnceAndRaisesTheVersionByOne() {
        VersionedParent stored = insertVersionedParent("order", 0);

        currentUser = "bob";
        VersionedParent request = copyOf(stored);
        request.setName("renamed");
        update(request);

        assertEquals(1, updateStatements().size());
        assertArrayEquals(new Object[]{1, "bob", "bob"}, storedParentColumns("VersionedParent", stored.getId()));
    }

    @Test
    void theCallersObjectGetsTheNewVersionAndUpdateScopedValuesWithoutARefresh() {
        VersionedParent stored = insertVersionedParent("order", 0);

        currentUser = "bob";
        VersionedParent request = copyOf(stored);
        request.setName("renamed");
        update(request);

        assertEquals(1, request.getVersion());
        assertEquals("bob", request.getModifiedBy());
        assertEquals("bob", request.getTouchedBy());
    }

    @Test
    void theSameObjectCanBeUpdatedTwiceWithoutARefresh() {
        VersionedParent stored = insertVersionedParent("order", 1);

        VersionedParent request = copyOf(stored);
        request.setName("first change");
        update(request);
        request.setName("second change");
        update(request);

        assertEquals(2, request.getVersion());
        assertArrayEquals(new Object[]{2, "alice", "alice"}, storedParentColumns("VersionedParent", stored.getId()));
    }

    @Test
    void theCallersObjectGetsTheNewVersionWhenTheFlushComesOnlyAtCommit() {
        VersionedParent stored = insertVersionedParent("order", 0);

        currentUser = "bob";
        VersionedParent request = copyOf(stored);
        template.update(request);
        transactionManager.commit(transactionStatus);

        assertEquals(1, request.getVersion());
        assertEquals("bob", request.getModifiedBy());
    }

    @Test
    void theCallersChildrenAreLeftAsTheCallerBuiltThem() {
        VersionedParent stored = insertVersionedParent("order", 1);

        VersionedParent request = copyOf(stored);
        List<VersionedChild> children = request.getChildren();
        VersionedChild child = children.get(0);
        update(request);

        assertSame(children, request.getChildren());
        assertSame(child, request.getChildren().get(0));
    }

    @Test
    void aLaterFlushOfTheSameTransactionDoesNotWriteTheRowAgain() {
        VersionedParent stored = insertVersionedParent("order", 0);

        currentUser = "bob";
        template.update(copyOf(stored));
        template.flush();
        sqlRecorder.clear();
        template.flush();

        assertEquals(List.of(), updateStatements());
        assertArrayEquals(new Object[]{1, "bob", "bob"}, storedParentColumns("VersionedParent", stored.getId()));
    }

    // ---- Parent unchanged, children changed ----

    @Test
    void aChangedChildIsWrittenWithTheParentAndAnUnchangedChildIsNot() {
        VersionedParent stored = insertVersionedParent("order", 2);
        VersionedChild changed = stored.getChildren().get(0);

        currentUser = "bob";
        VersionedParent request = copyOf(stored);
        request.getChildren().get(0).setItem("changed");
        update(request);

        assertEquals(1, updateStatements("VersionedParent").size());
        assertEquals(1, updateStatements("VersionedChild").size());
        assertArrayEquals(new Object[]{1, "bob", "bob"}, storedParentColumns("VersionedParent", stored.getId()));
        assertEquals("bob", storedChildModifiedBy("VersionedChild", changed.getId()));
        assertNull(storedChildModifiedBy("VersionedChild", stored.getChildren().get(1).getId()));
    }

    @Test
    void anAddedChildIsInsertedAndTheVersionedParentIsWrittenWithANewVersion() {
        VersionedParent stored = insertVersionedParent("order", 1);

        currentUser = "bob";
        VersionedParent request = copyOf(stored);
        request.getChildren().add(newVersionedChild("added", request));
        update(request);

        assertEquals(1, insertStatements("VersionedChild").size());
        assertEquals(1, updateStatements("VersionedParent").size());
        assertArrayEquals(new Object[]{1, "bob", "bob"}, storedParentColumns("VersionedParent", stored.getId()));
        assertEquals(2L, countChildren("VersionedChild", stored.getId()));
    }

    @Test
    void aRemovedChildWritesTheVersionedParentWithANewVersionAndLeavesTheChildRow() {
        VersionedParent stored = insertVersionedParent("order", 1);

        currentUser = "bob";
        VersionedParent request = copyOf(stored);
        request.getChildren().clear();
        update(request);

        assertEquals(1, updateStatements("VersionedParent").size());
        assertArrayEquals(new Object[]{1, "bob", "bob"}, storedParentColumns("VersionedParent", stored.getId()));
        // the generated service deletes the children left out of the list itself (findRemainingChildren)
        assertEquals(1L, countChildren("VersionedChild", stored.getId()));
    }

    @Test
    void anAddedChildIsInsertedAndTheUnversionedParentIsWrittenAndStamped() {
        PlainParent stored = insertPlainParent();

        currentUser = "bob";
        PlainParent request = copyOf(stored);
        request.getChildren().add(newPlainChild("added", request));
        update(request);

        assertEquals(1, insertStatements("PlainChild").size());
        assertEquals(1, updateStatements("PlainParent").size());
        assertArrayEquals(new Object[]{"bob", "bob"}, storedPlainParentColumns(stored.getId()));
        assertEquals(2L, countChildren("PlainChild", stored.getId()));
    }

    // ---- Concurrent saves of the same versioned parent ----

    @Test
    void aSaveFromAStaleCopyIsRejectedAfterAnotherSaveChangedOnlyAChild() {
        VersionedParent stored = insertVersionedParent("order", 1);
        VersionedParent first = copyOf(stored);
        VersionedParent second = copyOf(stored);

        first.getChildren().get(0).setItem("changed by first");
        update(first);

        second.setName("renamed by second");
        assertThrows(OptimisticLockingFailureException.class, () -> update(second));
    }

    @Test
    void aSaveFromAStaleCopyIsRejectedAfterAnotherSaveAddedAChild() {
        VersionedParent stored = insertVersionedParent("order", 1);
        VersionedParent first = copyOf(stored);
        VersionedParent second = copyOf(stored);

        first.getChildren().add(newVersionedChild("added by first", first));
        update(first);

        second.setName("renamed by second");
        assertThrows(OptimisticLockingFailureException.class, () -> update(second));
    }

    // ---- Loading the stored children ----

    @Test
    void theStoredChildrenAreLoadedInOneQueryNotOneEach() {
        VersionedParent stored = insertVersionedParent("order", 3);

        update(copyOf(stored));

        assertEquals(1, selectStatements("VersionedChild").size());
    }

    @Test
    void nothingIsLeftBoundToTheThreadAfterACommit() {
        VersionedParent stored = insertVersionedParent("order", 1);

        template.update(copyOf(stored));
        transactionManager.commit(transactionStatus);

        assertTrue(TransactionSynchronizationManager.getResourceMap().isEmpty());
    }

    @Test
    void nothingIsLeftBoundToTheThreadAfterARollback() {
        VersionedParent stored = insertVersionedParent("order", 1);

        template.update(copyOf(stored));
        transactionManager.rollback(transactionStatus);

        assertTrue(TransactionSynchronizationManager.getResourceMap().isEmpty());
    }

    // ---- Helpers ----

    /** Updates, flushes and clears, as WMGenericDaoImpl.update does, recording only the statements of the update. */
    private static void update(Object request) {
        sqlRecorder.clear();
        template.update(request);
        template.flush();
        template.clear();
    }

    private static VersionedParent insertVersionedParent(String name, int children) {
        VersionedParent parent = new VersionedParent();
        parent.setName(name);
        parent.setChildren(new ArrayList<>());
        for (int i = 0; i < children; i++) {
            parent.getChildren().add(newVersionedChild("item" + i, parent));
        }
        template.save(parent);
        template.flush();
        template.clear();
        return parent;
    }

    private static PlainParent insertPlainParent() {
        PlainParent parent = new PlainParent();
        parent.setName("order");
        parent.setChildren(new ArrayList<>(List.of(newPlainChild("item0", parent))));
        template.save(parent);
        template.flush();
        template.clear();
        return parent;
    }

    private static VersionedChild newVersionedChild(String item, VersionedParent parent) {
        VersionedChild child = new VersionedChild();
        child.setItem(item);
        child.setParent(parent);
        return child;
    }

    private static PlainChild newPlainChild(String item, PlainParent parent) {
        PlainChild child = new PlainChild();
        child.setItem(item);
        child.setParent(parent);
        return child;
    }

    /** A new object with the stored values, children included, as a request body deserializes into. */
    private static VersionedParent copyOf(VersionedParent stored) {
        VersionedParent copy = new VersionedParent();
        copy.setId(stored.getId());
        copy.setName(stored.getName());
        copy.setVersion(stored.getVersion());
        copy.setModifiedBy(stored.getModifiedBy());
        copy.setTouchedBy(stored.getTouchedBy());
        copy.setChildren(new ArrayList<>());
        for (VersionedChild child : stored.getChildren()) {
            VersionedChild childCopy = newVersionedChild(child.getItem(), copy);
            childCopy.setId(child.getId());
            childCopy.setModifiedBy(child.getModifiedBy());
            copy.getChildren().add(childCopy);
        }
        return copy;
    }

    private static PlainParent copyOf(PlainParent stored) {
        PlainParent copy = new PlainParent();
        copy.setId(stored.getId());
        copy.setName(stored.getName());
        copy.setModifiedBy(stored.getModifiedBy());
        copy.setTouchedBy(stored.getTouchedBy());
        copy.setChildren(new ArrayList<>());
        for (PlainChild child : stored.getChildren()) {
            PlainChild childCopy = newPlainChild(child.getItem(), copy);
            childCopy.setId(child.getId());
            copy.getChildren().add(childCopy);
        }
        return copy;
    }

    private static List<String> updateStatements() {
        return statements("update ");
    }

    private static List<String> updateStatements(String table) {
        return statements("update " + table.toLowerCase() + " ");
    }

    private static List<String> selectStatements(String table) {
        return sqlRecorder.statements().stream()
            .filter(sql -> sql.toLowerCase().startsWith("select ") && sql.toLowerCase().contains(" from " + table.toLowerCase() + " "))
            .toList();
    }

    private static List<String> insertStatements(String table) {
        return statements("insert into " + table.toLowerCase() + " ");
    }

    private static List<String> statements(String prefix) {
        return sqlRecorder.statements().stream()
            .filter(sql -> sql.toLowerCase().startsWith(prefix))
            .toList();
    }

    /** version, modifiedBy and touchedBy of a versioned parent. */
    private static Object[] storedParentColumns(String table, Long id) {
        return nativeRow("select version, modifiedBy, touchedBy from " + table + " where id = :id", id);
    }

    /** modifiedBy and touchedBy of an unversioned parent. */
    private static Object[] storedPlainParentColumns(Long id) {
        return nativeRow("select modifiedBy, touchedBy from PlainParent where id = :id", id);
    }

    private static Object storedChildModifiedBy(String table, Long id) {
        return template.execute(session -> session.createNativeQuery("select modifiedBy from " + table + " where id = :id", Object.class)
            .setParameter("id", id)
            .uniqueResult());
    }

    private static long countChildren(String table, Long parentId) {
        return template.execute(session -> ((Number) session.createNativeQuery(
                "select count(*) from " + table + " where parent_id = :id", Object.class)
            .setParameter("id", parentId)
            .uniqueResult()).longValue());
    }

    private static Object[] nativeRow(String sql, Long id) {
        return template.execute(session -> (Object[]) session.createNativeQuery(sql, Object[].class)
            .setParameter("id", id)
            .uniqueResult());
    }

    // ---- Fixtures: shaped like generated entities (mappedBy children, PERSIST and MERGE cascade) ----

    @Entity(name = "VersionedParent")
    public static class VersionedParent {
        @Id
        @GeneratedValue
        private Long id;
        private String name;
        @Version
        private Integer version;
        @WMValueInject(type = VariableType.SERVER, name = "currentUser", scopes = {Scope.UPDATE})
        private String modifiedBy;
        @WMValueInject(type = VariableType.SERVER, name = "currentUser", scopes = {Scope.INSERT, Scope.UPDATE})
        private String touchedBy;
        @OneToMany(mappedBy = "parent", cascade = {CascadeType.PERSIST, CascadeType.MERGE})
        private List<VersionedChild> children;

        public Long getId() {
            return id;
        }

        public void setId(Long id) {
            this.id = id;
        }

        public String getName() {
            return name;
        }

        public void setName(String name) {
            this.name = name;
        }

        public Integer getVersion() {
            return version;
        }

        public void setVersion(Integer version) {
            this.version = version;
        }

        public String getModifiedBy() {
            return modifiedBy;
        }

        public void setModifiedBy(String modifiedBy) {
            this.modifiedBy = modifiedBy;
        }

        public String getTouchedBy() {
            return touchedBy;
        }

        public void setTouchedBy(String touchedBy) {
            this.touchedBy = touchedBy;
        }

        public List<VersionedChild> getChildren() {
            return children;
        }

        public void setChildren(List<VersionedChild> children) {
            this.children = children;
        }
    }

    @Entity(name = "VersionedChild")
    public static class VersionedChild {
        @Id
        @GeneratedValue
        private Long id;
        private String item;
        @WMValueInject(type = VariableType.SERVER, name = "currentUser", scopes = {Scope.UPDATE})
        private String modifiedBy;
        @ManyToOne(fetch = FetchType.LAZY)
        @JoinColumn(name = "parent_id")
        private VersionedParent parent;

        public Long getId() {
            return id;
        }

        public void setId(Long id) {
            this.id = id;
        }

        public String getItem() {
            return item;
        }

        public void setItem(String item) {
            this.item = item;
        }

        public String getModifiedBy() {
            return modifiedBy;
        }

        public void setModifiedBy(String modifiedBy) {
            this.modifiedBy = modifiedBy;
        }

        public VersionedParent getParent() {
            return parent;
        }

        public void setParent(VersionedParent parent) {
            this.parent = parent;
        }
    }

    @Entity(name = "PlainParent")
    public static class PlainParent {
        @Id
        @GeneratedValue
        private Long id;
        private String name;
        @WMValueInject(type = VariableType.SERVER, name = "currentUser", scopes = {Scope.UPDATE})
        private String modifiedBy;
        @WMValueInject(type = VariableType.SERVER, name = "currentUser", scopes = {Scope.INSERT, Scope.UPDATE})
        private String touchedBy;
        @OneToMany(mappedBy = "parent", cascade = {CascadeType.PERSIST, CascadeType.MERGE})
        private List<PlainChild> children;

        public Long getId() {
            return id;
        }

        public void setId(Long id) {
            this.id = id;
        }

        public String getName() {
            return name;
        }

        public void setName(String name) {
            this.name = name;
        }

        public String getModifiedBy() {
            return modifiedBy;
        }

        public void setModifiedBy(String modifiedBy) {
            this.modifiedBy = modifiedBy;
        }

        public String getTouchedBy() {
            return touchedBy;
        }

        public void setTouchedBy(String touchedBy) {
            this.touchedBy = touchedBy;
        }

        public List<PlainChild> getChildren() {
            return children;
        }

        public void setChildren(List<PlainChild> children) {
            this.children = children;
        }
    }

    @Entity(name = "PlainChild")
    public static class PlainChild {
        @Id
        @GeneratedValue
        private Long id;
        private String item;
        @ManyToOne(fetch = FetchType.LAZY)
        @JoinColumn(name = "parent_id")
        private PlainParent parent;

        public Long getId() {
            return id;
        }

        public void setId(Long id) {
            this.id = id;
        }

        public String getItem() {
            return item;
        }

        public void setItem(String item) {
            this.item = item;
        }

        public PlainParent getParent() {
            return parent;
        }

        public void setParent(PlainParent parent) {
            this.parent = parent;
        }
    }
}
