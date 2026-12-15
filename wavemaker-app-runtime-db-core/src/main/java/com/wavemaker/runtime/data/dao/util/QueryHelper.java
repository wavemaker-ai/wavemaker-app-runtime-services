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

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.regex.Pattern;

import org.apache.commons.lang3.StringUtils;
import org.hibernate.Session;
import org.hibernate.dialect.Dialect;
import org.hibernate.query.NativeQuery;
import org.hibernate.query.Query;
import org.hibernate.query.spi.SqmQuery;
import org.hibernate.query.sqm.tree.select.SqmDynamicInstantiation;
import org.hibernate.query.sqm.tree.select.SqmSelectStatement;
import org.hibernate.query.sqm.tree.select.SqmSelection;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Sort;

import com.wavemaker.runtime.data.converters.JavaTypeConverters;
import com.wavemaker.runtime.data.dao.query.types.RuntimeParameterTypeResolver;
import com.wavemaker.runtime.data.dao.query.types.wmql.WMQLTypeHelper;
import com.wavemaker.runtime.data.filter.WMQueryInfo;
import com.wavemaker.runtime.data.model.JavaType;
import com.wavemaker.runtime.data.model.procedures.ProcedureParameter;
import com.wavemaker.runtime.data.model.procedures.ProcedureParameterType;
import com.wavemaker.runtime.data.model.procedures.RuntimeProcedure;
import com.wavemaker.runtime.data.model.queries.QueryParameter;
import com.wavemaker.runtime.data.model.queries.RuntimeQuery;
import com.wavemaker.runtime.data.transform.Transformers;
import com.wavemaker.runtime.data.transform.WMResultTransformer;
import com.wavemaker.runtime.data.util.HibernateUtils;

public class QueryHelper {

    private static final Logger LOGGER = LoggerFactory.getLogger(QueryHelper.class);
    private static final String EMPTY_SPACE = " ";
    private static final String ORDER_PROPERTY_SEPARATOR = ",";
    private static final String BACK_TICK = "`";
    private static final String COUNT_QUERY_TEMPLATE = "select count(*) from ({0}) wmTempTable";
    private static final String ORDER_BY_QUERY_TEMPLATE = "select * from ({0}) wmTempTable";
    private static final String SELECT_COUNT1 = "select count(*) ";
    private static final String FROM = " FROM ";
    private static final String FROM_HQL = "FROM"; //For a Select (*) hibernate query.
    private static final String GROUP_BY = " group by ";
    private static final String ORDER_BY = " order by ";
    private static final Pattern SELECT_CLAUSE = Pattern.compile("\\s*select\\b", Pattern.CASE_INSENSITIVE);

    private QueryHelper() {
    }

    public static String applySortingForNativeQuery(
        String queryString, Sort sort, WMResultTransformer transformer, Dialect dialect) {
        String withOrderBy = queryString;
        if (sort != null && sort.iterator().hasNext()) {
            withOrderBy = ORDER_BY_QUERY_TEMPLATE.replace("{0}", queryString) +
                ORDER_BY +
                buildOrderByClause(sort, ((Function<String, String>) transformer::aliasFromFieldName)
                    .andThen(QueryHelper::quoteWithBackTick)
                    .andThen(dialect::quote));
        }
        return withOrderBy;
    }

    public static String applySortingForHqlQuery(String queryString, Sort sort) {
        String withOrderBy = queryString;

        if (sort != null && sort.iterator().hasNext()) {
            withOrderBy = queryString + ORDER_BY + buildOrderByClause(sort, property -> property);
        }

        return withOrderBy;
    }

    public static String applySortingForHqlQuery(String queryString, Sort sort, WMResultTransformer transformer) {
        String withOrderBy = queryString;

        if (sort != null && sort.iterator().hasNext()) {
            withOrderBy = queryString + ORDER_BY + buildOrderByClause(sort, transformer::aliasFromFieldName);
        }

        return withOrderBy;
    }

    private static String buildOrderByClause(Sort sort, Function<String, String> fieldMapper) {
        StringBuilder orderBy = new StringBuilder();
        final Iterator<Sort.Order> iterator = sort.iterator();
        while (iterator.hasNext()) {
            final Sort.Order order = iterator.next();

            final String property = fieldMapper.apply(order.getProperty());
            Sort.Direction direction = order.getDirection();
            if (direction == null) {
                direction = Sort.Direction.ASC;
            }
            orderBy.append(property)
                .append(EMPTY_SPACE)
                .append(direction.name());
            if (iterator.hasNext()) {
                orderBy.append(ORDER_PROPERTY_SEPARATOR);
            }
        }
        return orderBy.toString();
    }

    private static String quoteWithBackTick(final String str) {
        if (!StringUtils.isNotBlank(str)) {
            return str;
        }

        if (str.charAt(0) != '`') {
            return BACK_TICK + str + BACK_TICK;
        }

        return str;
    }

    public static void setResultTransformer(Query query, Class<?> type) {
        if (query instanceof NativeQuery || returnsTuples(query, query.getQueryString())) {
            query.setTupleTransformer(Transformers.aliasToMappedClass(type));
        }
    }

    /**
     * Tells whether the rows of the HQL query are to be transformed: it is written with a select clause, or it has an aliased selection.
     * The second covers the queries of Hibernate 7 that do not start with their select clause, like {@code from Employee e select e.name as name}.
     * A {@code select new} query is left out, its rows are already the objects it creates.
     *
     * @param hql the query as the user wrote it
     */
    public static boolean returnsTuples(Query<?> query, String hql) {
        return !createsObjects(query) && (hasSelectClause(hql) || hasReturnAliases(query));
    }

    /**
     * Tells whether the select clause of the HQL query creates objects, like {@code select new Dto(e.name)} or
     * {@code select distinct new map(e.name as name)}.
     */
    private static boolean createsObjects(Query<?> query) {
        if (query instanceof SqmQuery<?> sqmQuery && sqmQuery.getSqmStatement() instanceof SqmSelectStatement<?> select) {
            for (SqmSelection<?> selection : select.getQuerySpec().getSelectClause().getSelections()) {
                if (selection.getSelectableNode() instanceof SqmDynamicInstantiation<?>) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * Tells whether the select clause of the HQL query has any aliased selection, like {@code select e.name as name}.
     */
    private static boolean hasReturnAliases(Query<?> query) {
        if (query instanceof SqmQuery<?> sqmQuery && sqmQuery.getSqmStatement() instanceof SqmSelectStatement<?> select) {
            for (SqmSelection<?> selection : select.getQuerySpec().getSelectClause().getSelections()) {
                if (selection.getAlias() != null) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * Tells whether the HQL query starts with a select clause, with or without aliases. A column without an alias is named by its
     * position, as with Hibernate 5.
     *
     * <p>This reads the text of the query as the user wrote it, because the parsed query always has a select clause: Hibernate 7 adds one
     * to {@code from Employee e}, and {@link HqlQueries} to a query of several roots or joins.
     */
    static boolean hasSelectClause(String hql) {
        return SELECT_CLAUSE.matcher(hql).lookingAt();
    }

    public static Query createQuery(final Session session, final boolean isNative, final String query) {
        return (isNative) ? session.createNativeQuery(query) : HqlQueries.create(session, query);
    }

    public static Long getQueryResultCount(WMQueryInfo wmQueryInfo, boolean isNative, Session session, WMQLTypeHelper wmqlTypeHelper) {
        return getCountFromCountStringQuery(wmQueryInfo, isNative, session, wmqlTypeHelper);
    }

    private static Long getCountFromCountStringQuery(WMQueryInfo wmQueryInfo, final boolean isNative,
                                                     final Session session, WMQLTypeHelper wmqlTypeHelper) {
        try {
            final String strQuery = getCountQuery(wmQueryInfo.getQuery(), isNative);
            if (strQuery == null) {
                return maxCount();
            }

            return executeCountQuery(session, isNative, strQuery, wmQueryInfo, wmqlTypeHelper);
        } catch (Exception ex) {
            LOGGER.error("Count query operation failed", ex);
            return maxCount();
        }
    }

    public static Long executeCountQuery(
        final Session session, final boolean isNative, final String strQuery, final WMQueryInfo wmQueryInfo, WMQLTypeHelper wmqlTypeHelper) {
        Query<Integer> query = isNative ? session.createNativeQuery(strQuery) : HqlQueries.create(session, strQuery);
        ParametersConfigurator.configure(query, wmQueryInfo.getParameterValueMap(wmqlTypeHelper),
            new RuntimeParameterTypeResolver(wmQueryInfo.getParameters(), HibernateUtils.getTypeConfiguration(session), wmqlTypeHelper));
        Object result = query.uniqueResult();
        return result == null ? 0 : ((Number) result).longValue();
    }

    public static String getCountQuery(String query, boolean isNative) {
        query = query.trim();

        String countQuery = null;
        if (isNative) {
            countQuery = COUNT_QUERY_TEMPLATE.replace("{0}", query);
            LOGGER.debug("Got count query string {}", countQuery);
        } else {
            int index = StringUtils.indexOfIgnoreCase(query, GROUP_BY);
            if (index == -1) { //we generate count query if there is no group by in it..
                index = StringUtils.indexOfIgnoreCase(query, FROM_HQL);
                if (index >= 0) {
                    if (index != 0) {
                        index = StringUtils.indexOfIgnoreCase(query, FROM);
                        if (index > 0) {
                            query = query.substring(index);
                        }
                    }
                    index = StringUtils.indexOfIgnoreCase(query, ORDER_BY);
                    if (index >= 0) {
                        query = query.substring(0, index);
                    }
                    countQuery = SELECT_COUNT1 + query;
                }
            }
        }
        return countQuery;
    }

    private static long maxCount() {
        return (long) Integer.MAX_VALUE;
    }

    public static List<ProcedureParameter> prepareProcedureParameters(RuntimeProcedure procedure) {
        final List<ProcedureParameter> parameters = procedure.getParameters();
        for (final ProcedureParameter parameter : parameters) {
            final ProcedureParameterType parameterType = parameter.getParameterType();
            if (parameterType.isInParam()) {
                parameter.setTestValue(prepareParam(parameter, true));
            }
        }
        return parameters;
    }

    public static Object prepareParam(final QueryParameter parameter, final boolean isNative) {
        Object convertedValue;
        if (parameter.isList()) {
            convertedValue = new ArrayList<>();
            for (final Object object : (List<Object>) parameter.getTestValue()) {
                ((List<Object>) convertedValue).add(convertValue(parameter, object, isNative));
            }
        } else {
            convertedValue = convertValue(parameter, parameter.getTestValue(), isNative);
        }
        return convertedValue;
    }

    public static Object convertValue(QueryParameter parameter, Object value, boolean isNative) {
        final JavaType javaType = parameter.getType();
        Object convertedValue = value;
        if (value != null && javaType != JavaType.BLOB) {
            final String fromValue = String.valueOf(value);
            if (StringUtils.isNotBlank(fromValue) || parameter.getType() == JavaType.STRING) {
                convertedValue = JavaTypeConverters.get(javaType).fromString(fromValue);
                if (isNative) {
                    convertedValue = JavaTypeConverters.get(javaType).toDbValue(convertedValue, javaType.getClassType());
                }
            }
        }
        return convertedValue;
    }

    public static Query createQuery(
        RuntimeQuery runtimeQuery, final Map<String, Object> params, final Session session) {
        final Query query;
        if (runtimeQuery.isNativeSql()) {
            query = createNativeQuery(runtimeQuery.getQueryString(), params, session);
        } else {
            query = createHQLQuery(runtimeQuery.getQueryString(), params, session);
        }
        return query;
    }

    public static NativeQuery createNativeQuery(String queryString, Map<String, Object> params, final Session session) {
        NativeQuery sqlQuery = session.createNativeQuery(queryString);
        QueryHelper.setResultTransformer(sqlQuery, Map.class);
        ParametersConfigurator.configure(sqlQuery, params);
        return sqlQuery;
    }

    public static Query createHQLQuery(String queryString, Map<String, Object> params, final Session session) {
        Query hqlQuery = HqlQueries.create(session, queryString);
        if (returnsTuples(hqlQuery, queryString)) {
            hqlQuery.setTupleTransformer(Transformers.aliasToMappedClass(Map.class));
        }
        ParametersConfigurator.configure(hqlQuery, params);
        return hqlQuery;
    }
}
