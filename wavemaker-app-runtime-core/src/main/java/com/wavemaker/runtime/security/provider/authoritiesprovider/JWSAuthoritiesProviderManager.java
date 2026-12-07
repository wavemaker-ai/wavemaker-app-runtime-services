/*******************************************************************************
 * Copyright (C) 2024-2025 WaveMaker, Inc.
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

package com.wavemaker.runtime.security.provider.authoritiesprovider;

import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.Environment;

import com.wavemaker.app.security.models.config.rolemapping.RoleQueryType;
import com.wavemaker.runtime.data.dao.DatabaseQueryExecutorFactory;
import com.wavemaker.runtime.security.core.AuthoritiesProvider;
import com.wavemaker.runtime.security.provider.database.authorities.DefaultAuthoritiesProviderImpl;

public class JWSAuthoritiesProviderManager {

    private static final String SECURITY_PROVIDERS_JWS = "security.providers.jws.";

    private Map<String, AuthoritiesProvider> authoritiesProviders = new ConcurrentHashMap<>();

    @Autowired
    private Environment environment;

    /*
     * The factory comes from wavemaker-app-runtime-db, which an app without a data service does not have. It is needed
     * only for database role mapping, so it is resolved when such a provider is first used, not at startup.
     */
    @Autowired
    private ObjectProvider<DatabaseQueryExecutorFactory> databaseQueryExecutorFactory;

    public AuthoritiesProvider getAuthoritiesProvider(String providerId) {
        return this.authoritiesProviders.computeIfAbsent(providerId, authoritiesProvider -> {
            return getDatabaseAuthoritiesProvider(providerId);
        });
    }

    private AuthoritiesProvider getDatabaseAuthoritiesProvider(String providerId) {
        DefaultAuthoritiesProviderImpl defaultAuthoritiesProvider = new DefaultAuthoritiesProviderImpl();
        defaultAuthoritiesProvider.setHql(Objects.equals(environment.getProperty(SECURITY_PROVIDERS_JWS + providerId + ".database.queryType"), RoleQueryType.HQL.name()));
        defaultAuthoritiesProvider.setRolePrefix("ROLE_");
        defaultAuthoritiesProvider.setAuthoritiesByUsernameQuery(environment.getProperty(SECURITY_PROVIDERS_JWS + providerId + ".database.rolesByUsernameQuery"));
        defaultAuthoritiesProvider.setServiceName(environment.getProperty(SECURITY_PROVIDERS_JWS + providerId + ".database.modelName"));
        defaultAuthoritiesProvider.setExecutorFactory(databaseQueryExecutorFactory.getObject());
        return defaultAuthoritiesProvider;
    }
}
