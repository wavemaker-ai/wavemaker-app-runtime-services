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

import java.math.BigDecimal;
import java.math.BigInteger;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZonedDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.hibernate.SessionFactory;
import org.hibernate.engine.spi.SessionFactoryImplementor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import jakarta.persistence.metamodel.Attribute;
import jakarta.persistence.metamodel.EntityType;
import jakarta.persistence.metamodel.PluralAttribute;
import jakarta.persistence.metamodel.SingularAttribute;
import jakarta.persistence.metamodel.Type;

/**
 * The legacy mode of one data service, which has queries written for Hibernate 5: it upgrades its queries to the form Hibernate 7
 * accepts with {@link HqlRewriter}, using the types of the entities of its session factory, which it reads the first time it needs them.
 * The data service registers it in the properties of its session factory, under {@link HqlQueries#LEGACY_HQL}.
 *
 * <p>The upgraded query is checked by the HQL translator of Hibernate before it is used, as a query that {@code Session.createQuery}
 * rejects marks the transaction for rollback. When Hibernate rejects it, the query is run as it is written. A query is upgraded once for
 * a result type, and logged then, as it should be changed by whoever owns it.
 */
public final class LegacyHqlMode implements HqlRewriter.EntityTypes {

    private static final Logger LOGGER = LoggerFactory.getLogger(LegacyHqlMode.class);

    // the type of attribute of each Java type, see HqlRewriter.EntityTypes
    private static final Map<Class<?>, String> TYPES = new HashMap<>();

    static {
        for (Class<?> type : List.of(String.class, Character.class, char.class)) {
            TYPES.put(type, "string");
        }
        for (Class<?> type : List.of(Boolean.class, boolean.class)) {
            TYPES.put(type, "boolean");
        }
        for (Class<?> type : List.of(LocalDate.class, java.sql.Date.class)) {
            TYPES.put(type, "date");
        }
        for (Class<?> type : List.of(LocalDateTime.class, java.sql.Timestamp.class, java.util.Date.class, Instant.class, OffsetDateTime.class,
            ZonedDateTime.class)) {
            TYPES.put(type, "timestamp");
        }
        for (Class<?> type : List.of(Long.class, Integer.class, Short.class, Byte.class, BigInteger.class, long.class, int.class, short.class,
            byte.class)) {
            TYPES.put(type, "integer");
        }
        for (Class<?> type : List.of(Double.class, Float.class, BigDecimal.class, double.class, float.class)) {
            TYPES.put(type, "decimal");
        }
    }

    // keyed by the result type and the query, as the result type decides whether a select clause can be added
    private final Map<String, String> upgraded = new ConcurrentHashMap<>();
    private volatile Map<String, EntityType<?>> entities;

    /**
     * The query in the form Hibernate 7 accepts, or the query itself when it needs no change or Hibernate rejects the change.
     */
    String upgrade(SessionFactory sessionFactory, String hql, Class<?> resultType) {
        // A query of several roots or joins that is run for one entity, like Employee, gets no select clause of each of them,
        // as its rows would no longer be of that entity.
        boolean canAddSelect = resultType == null || resultType == Object[].class || resultType == Object.class;
        String key = (canAddSelect ? "" : resultType.getName()) + '\n' + hql;
        return upgraded.computeIfAbsent(key, ignored -> rewriteAndCheck(sessionFactory, hql, resultType, canAddSelect));
    }

    private String rewriteAndCheck(SessionFactory sessionFactory, String hql, Class<?> resultType, boolean canAddSelect) {
        if (entities == null) {
            Map<String, EntityType<?>> byName = new HashMap<>();
            sessionFactory.getMetamodel().getEntities().forEach(entity -> byName.put(entity.getName(), entity));
            entities = byName;
        }
        HqlRewriter.Result result = HqlRewriter.rewrite(hql, this, canAddSelect);
        if (!result.changed()) {
            return hql;
        }
        try {
            sessionFactory.unwrap(SessionFactoryImplementor.class).getQueryEngine().getHqlTranslator().translate(result.hql(), resultType);
        } catch (RuntimeException rejected) {
            LOGGER.warn("Hibernate 7 rejects the upgrade [{}] of the HQL query [{}], the query is run as it is written", result.hql(), hql,
                rejected);
            return hql;
        }
        LOGGER.warn("The HQL query [{}] is upgraded for Hibernate 7 to [{}] ({}). Change the query to this form.", hql, result.hql(),
            String.join("; ", result.changes()));
        return result.hql();
    }

    @Override
    public String typeOf(String entity, String attribute) {
        Attribute<?, ?> found = attributeOf(entity, attribute);
        return found == null || found.isAssociation() || found.isCollection() ? null : TYPES.get(found.getJavaType());
    }

    @Override
    public String targetOf(String entity, String association) {
        Attribute<?, ?> found = attributeOf(entity, association);
        if (found instanceof SingularAttribute<?, ?> singular && singular.getType() instanceof EntityType<?> target) {
            return target.getName();
        }
        if (found instanceof PluralAttribute<?, ?, ?> plural && plural.getElementType() instanceof EntityType<?> target) {
            return target.getName();
        }
        return null;
    }

    @Override
    public String idOf(String entity) {
        EntityType<?> type = entities.get(entity);
        if (type == null || !type.hasSingleIdAttribute()) {
            return null;
        }
        // an embedded id is a single attribute too, but it is not compared with a number
        return type.getSingularAttributes().stream()
            .filter(attribute -> attribute.isId() && attribute.getType().getPersistenceType() == Type.PersistenceType.BASIC)
            .map(Attribute::getName).findFirst().orElse(null);
    }

    private Attribute<?, ?> attributeOf(String entity, String attribute) {
        EntityType<?> type = entities.get(entity);
        if (type == null) {
            return null;
        }
        try {
            return type.getAttribute(attribute);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
