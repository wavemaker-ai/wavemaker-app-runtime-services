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
package com.wavemaker.runtime.security.enabled.configuration;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

import jakarta.servlet.Filter;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.support.GenericApplicationContext;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.authentication.RememberMeAuthenticationToken;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.core.GrantedAuthorityDefaults;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.access.intercept.FilterSecurityInterceptor;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.filter.UrlHandlerFilter;

import com.wavemaker.app.security.models.Permission;
import com.wavemaker.app.security.models.SecurityInterceptUrlEntry;
import com.wavemaker.runtime.security.matcher.AntPathRequestMatcher;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class SecurityEnabledBaseConfigurationRequestMapTest {

    private final List<SecurityInterceptUrlEntry> interceptUrls = new ArrayList<>(List.of(
        new SecurityInterceptUrlEntry("/services/**", Permission.Authenticated),
        new SecurityInterceptUrlEntry("/services/admin", Permission.Role, new String[]{"admin"}),
        new SecurityInterceptUrlEntry("/services/open", Permission.PermitAll)));

    private final GenericApplicationContext applicationContext = new GenericApplicationContext();

    @AfterEach
    public void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    public void interceptorPassesStartupValidation() {
        assertDoesNotThrow(() -> interceptor().afterPropertiesSet());
    }

    @Test
    public void specificRulesWinOverWildcardRules() {
        FilterSecurityInterceptor interceptor = interceptor();

        assertAllowed(interceptor, anonymous(), "/services/open");
        assertDenied(interceptor, anonymous(), "/services/other");
        assertDenied(interceptor, user("ROLE_user"), "/services/admin");
        assertAllowed(interceptor, user("ROLE_user"), "/services/other");
        assertAllowed(interceptor, user("ROLE_admin"), "/services/admin");
    }

    @Test
    public void defaultRulesPermitSecurityAndServiceDefinitionUrls() {
        FilterSecurityInterceptor interceptor = interceptor();

        assertAllowed(interceptor, anonymous(), "/services/security/info");
        assertAllowed(interceptor, anonymous(), "/services/servicedefs");
        assertAllowed(interceptor, anonymous(), "/index.html");
        assertDenied(interceptor, anonymous(), "/");
    }

    @Test
    public void roleRulesUseTheDefaultRolePrefix() {
        FilterSecurityInterceptor interceptor = interceptor();

        assertAllowed(interceptor, user("ROLE_admin"), "/services/admin");
        assertDenied(interceptor, user("admin"), "/services/admin");
    }

    @Test
    public void roleRulesUseTheConfiguredRolePrefix() {
        applicationContext.registerBean(GrantedAuthorityDefaults.class, () -> new GrantedAuthorityDefaults(""));
        FilterSecurityInterceptor interceptor = interceptor();

        assertAllowed(interceptor, user("admin"), "/services/admin");
        assertDenied(interceptor, user("ROLE_admin"), "/services/admin");
    }

    @Test
    public void rememberMeUserIsAuthenticatedAndAnonymousUserIsNot() {
        FilterSecurityInterceptor interceptor = interceptor();

        assertAllowed(interceptor, new RememberMeAuthenticationToken("key", "john", AuthorityUtils.createAuthorityList("ROLE_user")),
            "/services/other");
        assertDenied(interceptor, anonymous(), "/services/other");
    }

    @Test
    public void ignoredUrlsCoverStaticResourcesOnly() throws Exception {
        Method getDefaultAntMatchers = SecurityEnabledBaseConfiguration.class.getDeclaredMethod("getDefaultAntMatchers");
        getDefaultAntMatchers.setAccessible(true);
        String[] ignoredUrls = (String[]) getDefaultAntMatchers.invoke(configuration());

        assertTrue(ignoredUrls.length > 0);
        assertTrue(matchesAny(ignoredUrls, "/app.js"));
        assertTrue(matchesAny(ignoredUrls, "/login.html"));
        assertFalse(matchesAny(ignoredUrls, "/services/other"));
        assertFalse(matchesAny(ignoredUrls, "/index.html"));
    }

    @Test
    public void trailingSlashIsDeniedLikeThePathWithoutItWhenTrailingSlashMatchIsOn() throws Exception {
        FilterSecurityInterceptor interceptor = interceptor();
        Filter trailingSlashFilter = UrlHandlerFilter.trailingSlashHandler("/**").wrapRequest().build();

        assertDenied(trailingSlashFilter, interceptor, user("ROLE_user"), "/services/admin/");
        assertDenied(trailingSlashFilter, interceptor, anonymous(), "/services/other/");
        assertEquals("/services/open", assertAllowed(trailingSlashFilter, interceptor, anonymous(), "/services/open/").getRequestURI());
    }

    private void assertAllowed(FilterSecurityInterceptor interceptor, Authentication authentication, String path) {
        assertDoesNotThrow(() -> doFilter(null, interceptor, authentication, path), path);
    }

    private HttpServletRequest assertAllowed(Filter trailingSlashFilter, FilterSecurityInterceptor interceptor, Authentication authentication,
                                             String path) throws Exception {
        HttpServletRequest request = doFilter(trailingSlashFilter, interceptor, authentication, path);
        assertTrue(request != null, path);
        return request;
    }

    private void assertDenied(FilterSecurityInterceptor interceptor, Authentication authentication, String path) {
        assertThrows(AccessDeniedException.class, () -> doFilter(null, interceptor, authentication, path), path);
    }

    private void assertDenied(Filter trailingSlashFilter, FilterSecurityInterceptor interceptor, Authentication authentication, String path) {
        assertThrows(AccessDeniedException.class, () -> assertNull(doFilter(trailingSlashFilter, interceptor, authentication, path)), path);
    }

    private HttpServletRequest doFilter(Filter trailingSlashFilter, FilterSecurityInterceptor interceptor, Authentication authentication,
                                        String path) throws Exception {
        SecurityContextHolder.getContext().setAuthentication(authentication);
        MockHttpServletRequest request = new MockHttpServletRequest("GET", path);
        request.setServletPath(path);
        if (trailingSlashFilter == null) {
            MockFilterChain filterChain = new MockFilterChain();
            interceptor.doFilter(request, new MockHttpServletResponse(), filterChain);
            return (HttpServletRequest) filterChain.getRequest();
        }
        List<HttpServletRequest> servedRequests = new ArrayList<>();
        new MockFilterChain(new HttpServlet() {
            @Override
            protected void service(HttpServletRequest servedRequest, HttpServletResponse response) {
                servedRequests.add(servedRequest);
            }
        }, trailingSlashFilter, interceptor).doFilter(request, new MockHttpServletResponse());
        return servedRequests.isEmpty() ? null : servedRequests.get(0);
    }

    private boolean matchesAny(String[] patterns, String path) {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", path);
        request.setServletPath(path);
        for (String pattern : patterns) {
            if (AntPathRequestMatcher.antMatcher(pattern).matches(request)) {
                return true;
            }
        }
        return false;
    }

    private Authentication anonymous() {
        return new AnonymousAuthenticationToken("key", "anonymousUser", AuthorityUtils.createAuthorityList("ROLE_ANONYMOUS"));
    }

    private Authentication user(String authority) {
        return UsernamePasswordAuthenticationToken.authenticated("john", null, AuthorityUtils.createAuthorityList(authority));
    }

    private FilterSecurityInterceptor interceptor() {
        try {
            Method createFilterSecurityInterceptor = SecurityEnabledBaseConfiguration.class.getDeclaredMethod("createFilterSecurityInterceptor");
            createFilterSecurityInterceptor.setAccessible(true);
            return (FilterSecurityInterceptor) createFilterSecurityInterceptor.invoke(configuration());
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    private SecurityEnabledBaseConfiguration configuration() {
        if (!applicationContext.isActive()) {
            applicationContext.refresh();
        }
        SecurityEnabledBaseConfiguration configuration = new SecurityEnabledBaseConfiguration() {
            @Override
            public List<SecurityInterceptUrlEntry> securityInterceptUrlList() {
                return interceptUrls;
            }
        };
        ReflectionTestUtils.setField(configuration, "wmSecurityConfigurationList", List.of());
        ReflectionTestUtils.setField(configuration, "authenticationProvidersList", List.of());
        ReflectionTestUtils.setField(configuration, "applicationContext", applicationContext);
        return configuration;
    }
}
