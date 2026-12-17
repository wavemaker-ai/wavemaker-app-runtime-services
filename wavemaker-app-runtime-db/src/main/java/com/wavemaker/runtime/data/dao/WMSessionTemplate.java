/*******************************************************************************
 * Copyright (C) 2022-2023 WaveMaker, Inc.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 ******************************************************************************/
package com.wavemaker.runtime.data.dao;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.ListIterator;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Function;

import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import jakarta.persistence.EntityNotFoundException;
import jakarta.persistence.OptimisticLockException;
import jakarta.persistence.PersistenceException;
import jakarta.persistence.PersistenceUnitUtil;

import org.hibernate.Hibernate;
import org.hibernate.Session;
import org.hibernate.engine.spi.CascadeStyle;
import org.hibernate.engine.spi.CascadingActions;
import org.hibernate.engine.spi.SessionFactoryImplementor;
import org.hibernate.engine.spi.SharedSessionContractImplementor;
import org.hibernate.generator.Assigned;
import org.hibernate.persister.entity.EntityPersister;
import org.hibernate.type.Type;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.InvalidDataAccessApiUsageException;
import org.springframework.orm.jpa.EntityManagerFactoryUtils;
import org.springframework.orm.jpa.EntityManagerHolder;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.orm.jpa.vendor.HibernateJpaDialect;

import com.wavemaker.runtime.data.interceptors.ExplicitUpdates;

/**
 * Runs the work on the Hibernate session of the current transaction of the data service, or on a new session when there
 * is no transaction. The session factory is the {@code <serviceId>SessionFactory} bean, the transaction is the one of the
 * {@code <serviceId>TransactionManager} bean.
 */
public class WMSessionTemplate {

    private static final HibernateJpaDialect JPA_DIALECT = new HibernateJpaDialect();

    /** Ids per query when the stored children are loaded, below the 1000 values Oracle allows in one IN list. */
    private static final int CHILD_LOAD_CHUNK_SIZE = 500;

    private final EntityManagerFactory entityManagerFactory;

    public WMSessionTemplate(EntityManagerFactory entityManagerFactory) {
        this.entityManagerFactory = entityManagerFactory;
    }

    public SessionFactoryImplementor getSessionFactory() {
        // the entity manager factory bean is a proxy, which implements SessionFactory only
        return entityManagerFactory.unwrap(SessionFactoryImplementor.class);
    }

    /**
     * Runs the action. A failure of the persistence is thrown as the Spring {@code DataAccessException} which the
     * HibernateTemplate of Spring 5 threw, like DataIntegrityViolationException or ObjectOptimisticLockingFailureException.
     */
    public <T> T execute(Function<Session, T> action) {
        try {
            EntityManager transactionalEntityManager = EntityManagerFactoryUtils.getTransactionalEntityManager(entityManagerFactory);
            if (transactionalEntityManager != null) {
                return action.apply(transactionalEntityManager.unwrap(Session.class));
            }
            try (Session session = getSessionFactory().openSession()) {
                return action.apply(session);
            }
        } catch (PersistenceException e) {
            DataAccessException translated = JPA_DIALECT.translateExceptionIfPossible(e);
            throw translated == null ? e : translated;
        }
    }

    public void run(Consumer<Session> action) {
        execute(session -> {
            action.accept(session);
            return null;
        });
    }

    /**
     * The HibernateTemplate of Spring 5 refused a write on the new session it opened without a transaction, and in a read-only transaction. Outside a
     * transaction the session here is closed without a flush, so the write would be lost without a trace.
     */
    private void checkTransaction() {
        // the transaction of this template's own factory: JpaTransactionManager binds its holder under the entity manager factory.
        // A read in the transaction of another data service binds a holder too, but its entity manager is in no transaction
        boolean ownTransaction = TransactionSynchronizationManager.getResource(entityManagerFactory) instanceof EntityManagerHolder holder
            && holder.getEntityManager().isJoinedToTransaction();
        if (!ownTransaction || TransactionSynchronizationManager.isCurrentTransactionReadOnly()) {
            throw new InvalidDataAccessApiUsageException(
                "Write operations are not allowed without a read-write transaction: call it in a @Transactional method of the transaction manager of the data service");
        }
    }

    /**
     * Inserts the entity, as the save of Hibernate 5 did. Persist takes only new objects, so two things that save handled
     * are dealt with first: an id set on an entity whose id is generated is cleared, as save ignored it, and a child of a
     * cascaded relation that already has a row is replaced by its merged, managed copy, as the SAVE_UPDATE cascade
     * updated it. A child with a generated id that has no row fails with an {@link OptimisticLockException}, as the
     * update of that child by Hibernate 5 did.
     */
    public void save(Object entity) {
        checkTransaction();
        run(session -> {
            clearGeneratedIdentifier(session, entity);
            replaceExistingChildren(session, entity, Collections.newSetFromMap(new IdentityHashMap<>()));
            session.persist(entity);
        });
    }

    private EntityPersister persisterOf(Object entity) {
        return getSessionFactory().getMappingMetamodel().getEntityDescriptor(Hibernate.getClass(entity));
    }

    private static boolean hasGeneratedIdentifier(EntityPersister persister) {
        return !(persister.getGenerator() instanceof Assigned) && !persister.getIdentifierType().isComponentType();
    }

    /** Whether the entity carries an id that is not the unsaved value of its id (null, or 0 for a primitive). */
    private static boolean hasIdentifier(EntityPersister persister, Object entity) {
        Object id = persister.getIdentifier(entity);
        return id != null && !Boolean.TRUE.equals(persister.getIdentifierMapping().getUnsavedStrategy().isUnsaved(id));
    }

    private void clearGeneratedIdentifier(Session session, Object entity) {
        EntityPersister persister = persisterOf(entity);
        if (!session.contains(entity) && hasGeneratedIdentifier(persister) && hasIdentifier(persister, entity)) {
            SharedSessionContractImplementor sessionImplementor = session.unwrap(SharedSessionContractImplementor.class);
            persister.resetIdentifier(entity, persister.getIdentifier(entity), persister.getVersion(entity), sessionImplementor);
        }
    }

    /**
     * Replaces each child of a relation which cascades persist, and which already has a row, by its merged copy, so
     * persist meets only new and managed objects. The new children are walked the same way, as persist cascades
     * through them too.
     */
    @SuppressWarnings("unchecked")
    private void replaceExistingChildren(Session session, Object owner, Set<Object> visited) {
        if (!visited.add(owner)) {
            return;
        }
        EntityPersister persister = persisterOf(owner);
        Type[] types = persister.getPropertyTypes();
        CascadeStyle[] cascadeStyles = persister.getPropertyCascadeStyles();
        Object[] values = persister.getValues(owner);
        for (int i = 0; i < values.length; i++) {
            if (values[i] == null || !cascadeStyles[i].doCascade(CascadingActions.PERSIST)) {
                continue;
            }
            if (types[i].isCollectionType()) {
                if (values[i] instanceof Collection<?> children && Hibernate.isInitialized(children)) {
                    replaceExistingChildrenIn(session, (Collection<Object>) children, visited);
                }
            } else if (types[i].isEntityType()) {
                Object existing = existingCopy(session, values[i]);
                if (existing != null) {
                    persister.setValue(owner, i, existing);
                } else if (!session.contains(values[i])) {
                    replaceExistingChildren(session, values[i], visited);
                }
            }
        }
    }

    private void replaceExistingChildrenIn(Session session, Collection<Object> children, Set<Object> visited) {
        if (children instanceof List<Object> list) {
            for (ListIterator<Object> iterator = list.listIterator(); iterator.hasNext(); ) {
                Object child = iterator.next();
                Object existing = existingCopy(session, child);
                if (existing != null) {
                    iterator.set(existing);
                } else if (child != null && !session.contains(child)) {
                    replaceExistingChildren(session, child, visited);
                }
            }
            return;
        }
        Map<Object, Object> replacements = new IdentityHashMap<>();
        for (Object child : children) {
            Object existing = existingCopy(session, child);
            if (existing != null) {
                replacements.put(child, existing);
            } else if (child != null && !session.contains(child)) {
                replaceExistingChildren(session, child, visited);
            }
        }
        replacements.forEach((child, existing) -> {
            children.remove(child);
            children.add(existing);
        });
    }

    /**
     * The merged, managed copy of a child which already has a row, or null for a child that is new or already
     * managed. A child with an assigned id and no row is new: persist inserts it, as the SAVE_UPDATE cascade did.
     */
    private Object existingCopy(Session session, Object child) {
        if (child == null || session.contains(child)) {
            return null;
        }
        EntityPersister persister = persisterOf(child);
        if (!hasIdentifier(persister, child)) {
            return null;
        }
        Object id = persister.getIdentifier(child);
        if (session.find(Hibernate.getClass(child), id) == null) {
            if (hasGeneratedIdentifier(persister)) {
                throw new OptimisticLockException("The entity " + child.getClass().getName() + " with id " + id + " has no row to update");
            }
            return null;
        }
        // the row is loaded by the find, so the merge only copies the child's values onto it
        return session.merge(child);
    }

    /**
     * Updates the row of the entity. An entity which has no row fails with an {@link OptimisticLockException}, as the
     * update of Hibernate 5 did, where merge would insert it. The row is written at the next flush even when nothing in
     * it changed, as the update of Hibernate 5 wrote it: its version goes up and its UPDATE-scope values are applied, so
     * a save that changed only the children still conflicts with a concurrent save of the same entity. This relies on
     * the {@code WMEntityInterceptor} of the data service. A child is written only when it changed. After that flush the
     * new version and the other written column values are copied onto the entity passed in, as the update of Hibernate 5
     * left them on it, so the same object can be updated again without a refresh.
     */
    public void update(Object entity) {
        checkTransaction();
        run(session -> {
            Object id = session.getEntityManagerFactory().getPersistenceUnitUtil().getIdentifier(entity);
            if (id == null || session.find(Hibernate.getClass(entity), id) == null) {
                throw new OptimisticLockException("The entity " + entity.getClass().getName() + " with id " + id + " has no row to update");
            }
            persistNewChildren(session, entity);
            loadStoredChildren(session, entity);
            Object managed = session.merge(entity);
            ExplicitUpdates.register(managed, () -> copyWrittenValues(managed, entity));
        });
    }

    /**
     * Copies the column values of the managed copy, its version included, onto the entity the caller passed. Relations
     * and collections stay as the caller built them, so the caller never holds objects of the session.
     */
    private void copyWrittenValues(Object managed, Object entity) {
        if (managed == entity) {
            return;
        }
        EntityPersister persister = persisterOf(managed);
        Type[] types = persister.getPropertyTypes();
        Object[] values = persister.getValues(managed);
        for (int i = 0; i < types.length; i++) {
            if (!types[i].isAssociationType()) {
                persister.setValue(entity, i, types[i].deepCopy(values[i], getSessionFactory()));
            }
        }
    }

    /**
     * Loads the stored children of the cascaded collections in one query per child type and chunk of ids, so the merge
     * finds them in the session instead of loading each one with its own query.
     */
    private void loadStoredChildren(Session session, Object entity) {
        EntityPersister persister = getSessionFactory().getMappingMetamodel().getEntityDescriptor(Hibernate.getClass(entity));
        Type[] types = persister.getPropertyTypes();
        CascadeStyle[] cascadeStyles = persister.getPropertyCascadeStyles();
        Object[] values = persister.getValues(entity);
        PersistenceUnitUtil persistenceUnitUtil = session.getEntityManagerFactory().getPersistenceUnitUtil();
        Map<Class<?>, List<Object>> idsByType = new HashMap<>();
        for (int i = 0; i < values.length; i++) {
            if (!types[i].isCollectionType() || !cascadeStyles[i].doCascade(CascadingActions.MERGE)
                || !(values[i] instanceof Collection<?> children) || !Hibernate.isInitialized(children)) {
                continue;
            }
            for (Object child : children) {
                Object childId = child == null ? null : persistenceUnitUtil.getIdentifier(child);
                if (childId != null && !session.contains(child)) {
                    idsByType.computeIfAbsent(Hibernate.getClass(child), type -> new ArrayList<>()).add(childId);
                }
            }
        }
        idsByType.forEach((type, ids) -> {
            for (int from = 0; from < ids.size(); from += CHILD_LOAD_CHUNK_SIZE) {
                session.findMultiple(type, ids.subList(from, Math.min(from + CHILD_LOAD_CHUNK_SIZE, ids.size())));
            }
        });
    }

    /**
     * The update of Hibernate 5 saved the new children of a cascaded collection as the objects the caller passed, so the
     * generated service could use them afterwards, like the findRemainingChildren query of its update. Merge persists a
     * copy of a new child instead and leaves the caller's object unsaved, which Hibernate 7 rejects as a query parameter
     * (TransientObjectException). Persisting the new children first keeps them the managed instances, and the merge then
     * returns them as they are.
     */
    private void persistNewChildren(Session session, Object entity) {
        EntityPersister persister = getSessionFactory().getMappingMetamodel().getEntityDescriptor(Hibernate.getClass(entity));
        Type[] types = persister.getPropertyTypes();
        CascadeStyle[] cascadeStyles = persister.getPropertyCascadeStyles();
        Object[] values = persister.getValues(entity);
        PersistenceUnitUtil persistenceUnitUtil = session.getEntityManagerFactory().getPersistenceUnitUtil();
        for (int i = 0; i < values.length; i++) {
            if (!types[i].isCollectionType() || !cascadeStyles[i].doCascade(CascadingActions.MERGE)
                || !(values[i] instanceof Collection<?> children) || !Hibernate.isInitialized(children)) {
                continue;
            }
            for (Object child : children) {
                if (child != null && persistenceUnitUtil.getIdentifier(child) == null && !session.contains(child)) {
                    session.persist(child);
                }
            }
        }
    }

    public void delete(Object entity) {
        checkTransaction();
        run(session -> session.remove(session.contains(entity) ? entity : session.merge(entity)));
    }

    /**
     * Reloads the entity from the database. An entity which is not in the session, like the one passed to
     * {@link #update(Object)}, which merges a managed copy of it, is not refreshed itself: Hibernate 7 rejects that. The
     * managed copy is refreshed and its state is copied onto the entity, so the entity gets the stored values, as the
     * refresh of an entity attached by the update of Hibernate 5 did.
     */
    public void refresh(Object entity) {
        run(session -> {
            if (session.contains(entity)) {
                session.refresh(entity);
                return;
            }
            Class<?> entityClass = Hibernate.getClass(entity);
            Object id = session.getEntityManagerFactory().getPersistenceUnitUtil().getIdentifier(entity);
            Object managed = id == null ? null : session.find(entityClass, id);
            if (managed == null) {
                throw new EntityNotFoundException("The entity " + entityClass.getName() + " with id " + id + " has no row to refresh");
            }
            session.refresh(managed);
            EntityPersister persister = getSessionFactory().getMappingMetamodel().getEntityDescriptor(entityClass);
            persister.setValues(entity, persister.getValues(managed));
        });
    }

    public void evict(Object entity) {
        run(session -> session.evict(entity));
    }

    public void flush() {
        run(Session::flush);
    }
}
