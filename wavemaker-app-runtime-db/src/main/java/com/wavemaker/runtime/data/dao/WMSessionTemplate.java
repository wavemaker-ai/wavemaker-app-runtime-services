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

import java.util.function.Consumer;
import java.util.function.Function;

import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import jakarta.persistence.OptimisticLockException;
import jakarta.persistence.PersistenceException;

import org.hibernate.Hibernate;
import org.hibernate.Session;
import org.hibernate.engine.spi.SessionFactoryImplementor;
import org.springframework.dao.DataAccessException;
import org.springframework.orm.jpa.EntityManagerFactoryUtils;
import org.springframework.orm.jpa.vendor.HibernateJpaDialect;

/**
 * Runs the work on the Hibernate session of the current transaction of the data service, or on a new session when there
 * is no transaction. The session factory is the {@code <serviceId>SessionFactory} bean, the transaction is the one of the
 * {@code <serviceId>TransactionManager} bean.
 */
public class WMSessionTemplate {

    private static final HibernateJpaDialect JPA_DIALECT = new HibernateJpaDialect();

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

    public void save(Object entity) {
        run(session -> session.persist(entity));
    }

    /**
     * Updates the row of the entity and returns the managed copy the state was merged into, which is the one to use
     * from here on, as the passed entity stays detached. An entity which has no row fails with an
     * {@link OptimisticLockException}, as the update of Hibernate 5 did, where merge would insert it.
     */
    public <T> T update(T entity) {
        return execute(session -> {
            Object id = session.getEntityManagerFactory().getPersistenceUnitUtil().getIdentifier(entity);
            if (id == null || session.find(Hibernate.getClass(entity), id) == null) {
                throw new OptimisticLockException("The entity " + entity.getClass().getName() + " with id " + id + " has no row to update");
            }
            return session.merge(entity);
        });
    }

    public void delete(Object entity) {
        run(session -> session.remove(session.contains(entity) ? entity : session.merge(entity)));
    }

    /**
     * Reloads the entity from the database. The entity has to be in the session, like the one {@link #update(Object)}
     * returns, as Hibernate 7 rejects the refresh of a detached entity.
     */
    public void refresh(Object entity) {
        run(session -> session.refresh(entity));
    }

    public void evict(Object entity) {
        run(session -> session.evict(entity));
    }

    public void flush() {
        run(Session::flush);
    }
}
