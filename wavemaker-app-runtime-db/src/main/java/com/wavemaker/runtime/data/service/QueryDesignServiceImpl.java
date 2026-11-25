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
package com.wavemaker.runtime.data.service;

import java.util.List;
import java.util.Map;

import jakarta.persistence.EntityManagerFactory;

import org.apache.commons.lang3.exception.ExceptionUtils;
import org.hibernate.QueryException;
import org.hibernate.Session;
import org.hibernate.exception.SQLGrammarException;
import org.hibernate.query.Query;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.orm.jpa.EntityManagerFactoryUtils;
import org.springframework.web.multipart.MultipartHttpServletRequest;

import com.wavemaker.commons.MessageResource;
import com.wavemaker.commons.WMRuntimeException;
import com.wavemaker.commons.util.StringTemplate;
import com.wavemaker.runtime.commons.WMAppContext;
import com.wavemaker.runtime.data.dao.query.WMQueryExecutor;
import com.wavemaker.runtime.data.exception.InvalidQueryException;
import com.wavemaker.runtime.data.model.DesignServiceResponse;
import com.wavemaker.runtime.data.model.queries.RuntimeQuery;
import com.wavemaker.runtime.data.model.returns.ReturnProperty;
import com.wavemaker.runtime.data.util.HQLQueryUtils;
import com.wavemaker.runtime.data.util.MultipartQueryUtils;

/**
 * @author <a href="mailto:dilip.gundu@wavemaker.com">Dilip Kumar</a>
 * @since 3/11/16
 */
public class QueryDesignServiceImpl extends AbstractDesignService implements QueryDesignService {

    private static final StringTemplate QUERY_EXECUTOR_BEAN_ST = new StringTemplate("${serviceId}WMQueryExecutor");
    private static final StringTemplate SESSION_FACTORY_BEAN_ST = new StringTemplate("${serviceId}SessionFactory");

    @Override
    public DesignServiceResponse testRunQuery(
        final String serviceId, final MultipartHttpServletRequest request, final Pageable pageable) {
        RuntimeQuery query = MultipartQueryUtils.readContent(request, RuntimeQuery.class);
        MultipartQueryUtils.setMultiparts(query.getParameters(), request.getMultiFileMap());
        return testRunQuery(serviceId, query, pageable);
    }

    @Override
    public DesignServiceResponse testRunQuery(
        final String serviceId, final RuntimeQuery query, final Pageable pageable) {
        try {
            final Object results = _runQuery(serviceId, query, pageable);
            List<ReturnProperty> meta;

            if (DesignTimeServiceUtils.isDMLOrUpdateQuery(query)) {
                meta = DesignTimeServiceUtils.getMetaForDML();
            } else {
                if (query.isNativeSql()) {
                    meta = extractMetaFromResults(((Page<Object>) results).getContent());
                } else {
                    meta = executeInTransaction(serviceId, status -> extractMetaForHql(serviceId, query));
                }
            }
            return new DesignServiceResponse(results, meta);
        } catch (RuntimeException e) {
            throw invalidQueryOrSame(e);
        }
    }

    @Override
    public Object executeQuery(final String serviceId, final RuntimeQuery query, final Pageable pageable) {
        if (DesignTimeServiceUtils.isDMLOrUpdateQuery(query)) {
            throw new WMRuntimeException(MessageResource.create("com.wavemaker.runtime.update.query.not.allowed"));
        }
        try {
            return _runQuery(serviceId, query, pageable);
        } catch (RuntimeException e) {
            throw invalidQueryOrSame(e);
        }
    }

    /**
     * Hibernate reports a query it rejects as an IllegalArgumentException with its QueryException as the cause, and
     * SQL the database rejects as a SQLGrammarException, which Spring wraps. Such a failure becomes an
     * InvalidQueryException with the message of Hibernate or of the database, any other one stays as it is.
     */
    private static RuntimeException invalidQueryOrSame(final RuntimeException e) {
        final QueryException queryException = ExceptionUtils.throwableOfType(e, QueryException.class);
        if (queryException != null) {
            return new InvalidQueryException(queryException.getMessage(), e);
        }
        final SQLGrammarException sqlGrammarException = ExceptionUtils.throwableOfType(e, SQLGrammarException.class);
        if (sqlGrammarException != null) {
            return new InvalidQueryException(sqlGrammarException.getSQLException().getMessage(), e);
        }
        return e;
    }

    protected Object _runQuery(final String serviceId, final RuntimeQuery query, final Pageable pageable) {
        final Map<String, String> map = getStringTemplateMap(serviceId);
        final String queryExecutorBeanName = QUERY_EXECUTOR_BEAN_ST.substitute(map);
        return executeInTransaction(serviceId, status -> {
            WMQueryExecutor queryExecutor = WMAppContext.getInstance().getSpringBean(queryExecutorBeanName);
            Object response;
            if (DesignTimeServiceUtils.isDMLOrUpdateQuery(query)) {
                response = queryExecutor.executeRuntimeQueryForUpdate(query);
            } else {
                response = queryExecutor.executeRuntimeQuery(query, pageable);
            }
            return response;
        });
    }

    protected List<ReturnProperty> extractMetaForHql(final String serviceId, final RuntimeQuery query) {
        final String sessionFactoryBeanName = SESSION_FACTORY_BEAN_ST.substitute(getStringTemplateMap(serviceId));

        // the session of the transaction this runs in, there is no current session context with the JPA session factory
        final EntityManagerFactory factory = WMAppContext.getInstance().getSpringBean(sessionFactoryBeanName);
        final Session session = EntityManagerFactoryUtils.getTransactionalEntityManager(factory).unwrap(Session.class);
        final Query hqlQuery = session.createQuery(query.getQueryString());

        return HQLQueryUtils.extractMetaForHql(hqlQuery);
    }
}
