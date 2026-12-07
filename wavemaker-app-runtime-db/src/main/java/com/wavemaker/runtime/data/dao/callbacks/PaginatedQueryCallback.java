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
package com.wavemaker.runtime.data.dao.callbacks;

import java.util.List;
import java.util.Optional;
import java.util.function.Function;

import org.hibernate.Session;
import org.hibernate.query.Query;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.support.PageableExecutionUtils;

import com.wavemaker.runtime.data.dao.query.providers.PaginatedQueryProvider;
import com.wavemaker.runtime.data.dao.query.providers.ParametersProvider;

/**
 * @author <a href="mailto:dilip.gundu@wavemaker.com">Dilip Kumar</a>
 * @since 3/8/17
 */
public class PaginatedQueryCallback<R> implements Function<Session, Page<R>> {

    private final PaginatedQueryProvider<R> queryProvider;
    private final ParametersProvider parametersProvider;
    private final Pageable pageable;

    public PaginatedQueryCallback(
        final PaginatedQueryProvider<R> queryProvider, final ParametersProvider parametersProvider,
        final Pageable pageable) {
        this.queryProvider = queryProvider;
        this.parametersProvider = parametersProvider;
        this.pageable = pageable;
    }

    @Override
    public Page<R> apply(final Session session) {
        // The select runs before the count: a failed statement aborts a Postgres transaction, so a count that failed
        // first would make the select fail with "current transaction is aborted" instead of its own result or error.
        final Query<R> selectQuery = queryProvider.getQuery(session, pageable, parametersProvider);
        final List<R> result = selectQuery.list();

        final Optional<Query<Number>> countQuery = queryProvider.getCountQuery(session, parametersProvider);
        if (countQuery.isEmpty()) {
            return new PageImpl<>(result, pageable, Integer.MAX_VALUE);
        }
        // The count runs only when the page does not already give the total. A failed count is not caught: Hibernate
        // marks the transaction rollback-only on that failure, so it could not commit anyway; the caller gets the error.
        return PageableExecutionUtils.getPage(result, pageable,
            () -> countQuery.get().uniqueResultOptional().map(Number::longValue).orElse((long) Integer.MAX_VALUE));
    }
}
