/*******************************************************************************
 * Copyright (C) 2026 WaveMaker, Inc.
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

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.MapPropertySource;
import org.springframework.security.core.GrantedAuthority;

import com.wavemaker.app.security.models.config.openid.OpenIdProviderConfig;
import com.wavemaker.app.security.models.config.rolemapping.DatabaseRoleMappingConfig;
import com.wavemaker.runtime.data.dao.DatabaseQueryExecutor;
import com.wavemaker.runtime.data.dao.DatabaseQueryExecutorFactory;
import com.wavemaker.runtime.security.core.AuthenticationContext;
import com.wavemaker.runtime.security.core.AuthoritiesProvider;
import com.wavemaker.runtime.security.provider.jws.JWSSecurityProviderConfiguration;
import com.wavemaker.runtime.security.provider.openid.OpenIdProviderConfigRegistry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * The DatabaseQueryExecutorFactory bean comes only from wavemaker-app-runtime-db, which an app without a data service
 * does not have. The JWS and OpenID authorities provider managers are created whenever that provider is active, and
 * need the factory only for database role mapping, so the context must start without it, and database role mapping
 * must still use it when it is there.
 */
public class AuthoritiesProviderManagerContextTest {

    private static final String SERVICE_NAME = "hrdb";

    @Test
    public void jwsManagerStartsWithoutDatabaseQueryExecutorFactory() {
        try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext()) {
            context.registerBean(JWSAuthoritiesProviderManager.class);
            context.refresh();
            assertNotNull(context.getBean(JWSAuthoritiesProviderManager.class));
        }
    }

    @Test
    public void openidManagerStartsWithoutDatabaseQueryExecutorFactory() {
        try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext()) {
            context.registerBean(OpenIdProviderConfigRegistry.class, () -> mock(OpenIdProviderConfigRegistry.class));
            context.registerBean(OpenidAuthoritiesProviderManager.class);
            context.refresh();
            assertNotNull(context.getBean(OpenidAuthoritiesProviderManager.class));
        }
    }

    @Configuration(proxyBeanMethods = false)
    @EnableConfigurationProperties
    static class ConfigurationPropertiesBinding {
    }

    @Test
    public void jwsSecurityConfigurationStartsWithoutDatabaseQueryExecutorFactory() {
        try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext()) {
            context.getEnvironment().getPropertySources().addFirst(new MapPropertySource("test", Map.of(
                "security.enabled", "true",
                "security.activeProviders", "JWS.jws1",
                "security.providers.jws.jws1.issuerUrl", "https://issuer.example.com")));
            context.register(ConfigurationPropertiesBinding.class, JWSSecurityProviderConfiguration.class);
            context.refresh();
            assertNotNull(context.getBean(JWSAuthoritiesProviderManager.class));
        }
    }

    @Test
    public void jwsDatabaseRoleMappingUsesDatabaseQueryExecutorFactory() {
        try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext()) {
            context.getEnvironment().getPropertySources().addFirst(new MapPropertySource("test", Map.of(
                "security.providers.jws.jws1.database.modelName", SERVICE_NAME,
                "security.providers.jws.jws1.database.rolesByUsernameQuery", "SELECT role FROM UserRole WHERE username = ?")));
            context.registerBean(DatabaseQueryExecutorFactory.class, AuthoritiesProviderManagerContextTest::executorFactory);
            context.registerBean(JWSAuthoritiesProviderManager.class);
            context.refresh();

            AuthoritiesProvider authoritiesProvider = context.getBean(JWSAuthoritiesProviderManager.class).getAuthoritiesProvider("jws1");
            assertRoleAdminLoaded(authoritiesProvider);
        }
    }

    @Test
    public void openidDatabaseRoleMappingUsesDatabaseQueryExecutorFactory() {
        DatabaseRoleMappingConfig roleMappingConfig = new DatabaseRoleMappingConfig();
        roleMappingConfig.setModelName(SERVICE_NAME);
        roleMappingConfig.setRoleQuery("SELECT role FROM UserRole WHERE username = ?");
        OpenIdProviderConfig providerConfig = new OpenIdProviderConfig();
        providerConfig.setRoleMappingEnabled(true);
        providerConfig.setRoleMappingConfig(roleMappingConfig);
        OpenIdProviderConfigRegistry registry = mock(OpenIdProviderConfigRegistry.class);
        when(registry.getOpenIdProviderConfig("openid1")).thenReturn(providerConfig);

        try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext()) {
            context.registerBean(OpenIdProviderConfigRegistry.class, () -> registry);
            context.registerBean(DatabaseQueryExecutorFactory.class, AuthoritiesProviderManagerContextTest::executorFactory);
            context.registerBean(OpenidAuthoritiesProviderManager.class);
            context.refresh();

            AuthoritiesProvider authoritiesProvider = context.getBean(OpenidAuthoritiesProviderManager.class).getAuthoritiesProvider("openid1");
            assertRoleAdminLoaded(authoritiesProvider);
        }
    }

    private static DatabaseQueryExecutorFactory executorFactory() {
        DatabaseQueryExecutor executor = mock(DatabaseQueryExecutor.class);
        when(executor.execute(anyString(), anyMap())).thenReturn(List.of(Map.of("0", "admin")));
        DatabaseQueryExecutorFactory factory = mock(DatabaseQueryExecutorFactory.class);
        when(factory.getExecutor(eq(SERVICE_NAME), anyBoolean())).thenReturn(executor);
        return factory;
    }

    private static void assertRoleAdminLoaded(AuthoritiesProvider authoritiesProvider) {
        AuthenticationContext authenticationContext = mock(AuthenticationContext.class);
        when(authenticationContext.getUsername()).thenReturn("jane");
        List<GrantedAuthority> authorities = authoritiesProvider.loadAuthorities(authenticationContext);
        assertEquals(List.of("ROLE_admin"), authorities.stream().map(GrantedAuthority::getAuthority).toList());
    }
}
