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
package com.wavemaker.runtime.data.dao.query.providers;

import java.util.Map;
import java.util.Optional;

import org.apache.commons.lang3.tuple.Pair;
import org.hibernate.Session;
import org.hibernate.type.BasicType;
import org.hibernate.type.spi.TypeConfiguration;

import com.wavemaker.runtime.commons.variable.VariableType;
import com.wavemaker.runtime.commons.variable.VariableTypeHelper;
import com.wavemaker.runtime.data.dao.query.types.ParameterTypeResolver;
import com.wavemaker.runtime.data.dao.query.types.RuntimeParameterTypeResolver;
import com.wavemaker.runtime.data.dao.query.types.wmql.WMQLTypeHelper;
import com.wavemaker.runtime.data.exception.QueryParameterMismatchException;
import com.wavemaker.runtime.data.filter.WMQueryInfo;
import com.wavemaker.runtime.data.util.JavaTypeUtils;

/**
 * @author <a href="mailto:dilip.gundu@wavemaker.com">Dilip Kumar</a>
 * @since 4/8/17
 */
public class AppRuntimeParameterProvider implements ParametersProvider {

    private final Map<String, Object> parameters;
    private final ParameterTypeResolver resolver;

    public AppRuntimeParameterProvider(final Map<String, Object> parameters, final ParameterTypeResolver resolver) {
        this.parameters = parameters;
        this.resolver = resolver;
    }

    public AppRuntimeParameterProvider(WMQueryInfo queryInfo, TypeConfiguration typeConfiguration, WMQLTypeHelper wmqlTypeHelper) {
        this(queryInfo.getParameterValueMap(wmqlTypeHelper), new RuntimeParameterTypeResolver(queryInfo.getParameters(), typeConfiguration, wmqlTypeHelper));
    }

    @Override
    @SuppressWarnings("unchecked")
    public Object getValue(final Session session, final String name) {
        Object value = parameters.get(name);
        // looking for system variables, only for null values.
        if (value == null) {
            final Pair<VariableType, String> variableInfo = VariableTypeHelper.fromVariableName(name);
            VariableType variableType = variableInfo.getLeft();
            String variableName = variableInfo.getRight();
            if (variableType.isVariable()) {
                final Optional<BasicType<?>> type = getType(session, name);
                if (type.isPresent()) {
                    final Object rawValue = variableType.getValue(variableName);
                    value = rawValue == null ? null : JavaTypeUtils.convert(type.get().getReturnedClass().getCanonicalName(), rawValue);
                } else {
                    value = variableType.getValue(variableName);
                }
            } else if (!parameters.containsKey(name)) {
                // a parameter the query uses but the caller did not pass would otherwise be bound as null and
                // silently match no rows; a parameter passed with a null value is still bound as null
                throw new QueryParameterMismatchException("No value given for the query parameter: " + name);
            }
        }
        return value;
    }

    @Override
    public Optional<BasicType<?>> getType(final Session session, final String name) {
        return resolver.resolveType(name);
    }
}
