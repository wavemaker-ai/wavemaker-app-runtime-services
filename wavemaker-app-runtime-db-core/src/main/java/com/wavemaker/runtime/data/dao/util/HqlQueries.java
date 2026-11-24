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
package com.wavemaker.runtime.data.dao.util;

import org.hibernate.Session;
import org.hibernate.SessionFactory;
import org.hibernate.engine.spi.SessionFactoryImplementor;
import org.hibernate.query.Query;
import org.hibernate.query.sqm.spi.NamedSqmQueryMemento;

/**
 * Creates the HQL queries of the data services. For a data service that is not in legacy mode, the query is created as it is, with
 * no check or change.
 *
 * <p>A data service with {@code db.<serviceId>.legacyHqlCompatibility=true} (which the upgrade of a project sets for a data service that
 * has queries written for Hibernate 5) has a {@link LegacyHqlMode} in the properties of its session factory, under {@link #LEGACY_HQL},
 * which upgrades its queries to the form Hibernate 7 accepts before they are created.
 */
public final class HqlQueries {

    /**
     * The property of the session factory that holds the {@link LegacyHqlMode} of a data service in legacy mode.
     */
    public static final String LEGACY_HQL = "wm.legacy_hql";

    private HqlQueries() {
    }

    @SuppressWarnings("rawtypes")
    public static Query create(Session session, String hql) {
        return session.createQuery(hqlToRun(session, hql, null));
    }

    public static <T> Query<T> create(Session session, String hql, Class<T> resultType) {
        return session.createQuery(hqlToRun(session, hql, resultType), resultType);
    }

    @SuppressWarnings("rawtypes")
    public static Query createNamed(Session session, String name) {
        String hql = namedHqlToRun(session, name, null);
        return hql == null ? session.createNamedQuery(name) : session.createQuery(hql);
    }

    public static <T> Query<T> createNamed(Session session, String name, Class<T> resultType) {
        String hql = namedHqlToRun(session, name, resultType);
        return hql == null ? session.createNamedQuery(name, resultType) : session.createQuery(hql, resultType);
    }

    /**
     * The legacy mode of the data service of the session factory, or null when it is not in legacy mode.
     */
    private static LegacyHqlMode legacyModeOf(SessionFactory sessionFactory) {
        return sessionFactory.getProperties().get(LEGACY_HQL) instanceof LegacyHqlMode legacyMode ? legacyMode : null;
    }

    /**
     * The HQL to run: the query as it is, or its upgraded form for a data service in legacy mode.
     */
    private static String hqlToRun(Session session, String hql, Class<?> resultType) {
        LegacyHqlMode legacyMode = legacyModeOf(session.getSessionFactory());
        return legacyMode == null || hql == null ? hql : legacyMode.upgrade(session.getSessionFactory(), hql, resultType);
    }

    /**
     * The HQL to run for a named query of a data service in legacy mode, or null when the named query is to be created as it is: the
     * data service is not in legacy mode, the query is not known, or it needs no change, so what its definition says besides the text
     * is kept.
     */
    private static String namedHqlToRun(Session session, String name, Class<?> resultType) {
        SessionFactory sessionFactory = session.getSessionFactory();
        LegacyHqlMode legacyMode = legacyModeOf(sessionFactory);
        NamedSqmQueryMemento<?> memento = legacyMode == null ? null : sessionFactory.unwrap(SessionFactoryImplementor.class)
            .getQueryEngine().getNamedObjectRepository().getSqmQueryMemento(name);
        if (memento == null) {
            return null;
        }
        String upgraded = legacyMode.upgrade(sessionFactory, memento.getHqlString(), resultType);
        return upgraded.equals(memento.getHqlString()) ? null : upgraded;
    }
}
