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
package com.wavemaker.runtime.data.dao.query.types;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

import org.hibernate.boot.registry.classloading.spi.ClassLoaderService;
import org.hibernate.engine.spi.SessionFactoryImplementor;
import org.hibernate.query.sqm.spi.NamedSqmQueryMemento;
import org.hibernate.type.BasicType;

import com.wavemaker.runtime.data.util.HibernateUtils;

/**
 * Resolves the declared ({@code <query-param>}) parameter types of the named queries of a session factory. Hibernate
 * keeps them for an HQL query; for a native query they are read from the hbm.xml query files the session factory
 * loaded (see {@link NativeQueryParameterTypes}).
 *
 * @author <a href="mailto:dilip.gundu@wavemaker.com">Dilip Kumar</a>
 * @since 21/7/17
 */
public class SessionBackedParameterResolver {

    // The setting through which DataServiceBeansRegistrar hands Hibernate the data service's query file.
    private static final String HBM_XML_FILES = "hibernate.hbm_xml_files";

    private final SessionFactoryImplementor factory;

    private final Map<String, Map<String, String>> nativeQueryParameterTypes;

    private final Map<String, ParameterTypeResolver> resolversCache;

    public SessionBackedParameterResolver(final SessionFactoryImplementor factory) {
        this.factory = factory;
        Object hbmXmlFiles = factory.getProperties().get(HBM_XML_FILES);
        ClassLoaderService classLoaderService = factory.getServiceRegistry().requireService(ClassLoaderService.class);
        this.nativeQueryParameterTypes = NativeQueryParameterTypes.read(
            hbmXmlFiles == null ? null : hbmXmlFiles.toString(), classLoaderService::locateResourceStream);

        resolversCache = new ConcurrentHashMap<>();
    }

    public ParameterTypeResolver getResolver(String queryName) {
        return resolversCache.computeIfAbsent(queryName, name -> {
            Map<String, BasicType<?>> typesMap = new HashMap<>();

            final NamedSqmQueryMemento<?> memento = factory.getQueryEngine().getNamedObjectRepository().getSqmQueryMemento(name);
            final Map<String, String> parameterTypes = memento != null ? memento.getParameterTypes() : nativeQueryParameterTypes.get(name);

            if (parameterTypes != null) {
                parameterTypes.forEach((paramName, paramType) -> {
                    final Optional<BasicType<?>> typeOptional = HibernateUtils.findType(factory.getTypeConfiguration(), paramType);
                    typeOptional.ifPresent(type -> typesMap.put(paramName, type));
                });
            }

            return parameterName -> Optional.ofNullable(typesMap.get(parameterName));
        });
    }

}
