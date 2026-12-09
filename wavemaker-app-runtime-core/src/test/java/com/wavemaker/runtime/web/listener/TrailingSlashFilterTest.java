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
package com.wavemaker.runtime.web.listener;

import java.io.IOException;

import jakarta.servlet.Filter;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.filter.UrlHandlerFilter;

import com.wavemaker.runtime.security.matcher.AntPathRequestMatcher;

import static org.junit.jupiter.api.Assertions.assertEquals;

public class TrailingSlashFilterTest {

    private final Filter trailingSlashFilter = UrlHandlerFilter.trailingSlashHandler("/**").wrapRequest().build();

    private final AntPathRequestMatcher securedMatcher = AntPathRequestMatcher.antMatcher("/services/x");

    @Test
    public void securedPathWithTrailingSlashIsDenied() throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();
        RecordingServlet servlet = new RecordingServlet();
        new MockFilterChain(servlet, trailingSlashFilter, securityFilter()).doFilter(request("/x/"), response);

        assertEquals(HttpServletResponse.SC_FORBIDDEN, response.getStatus());
        assertEquals(null, servlet.path);
    }

    @Test
    public void openPathWithTrailingSlashReachesTheServletWithoutIt() throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();
        RecordingServlet servlet = new RecordingServlet();
        new MockFilterChain(servlet, trailingSlashFilter, securityFilter()).doFilter(request("/y/"), response);

        assertEquals(HttpServletResponse.SC_OK, response.getStatus());
        assertEquals("/services/y", servlet.path);
    }

    private Filter securityFilter() {
        return (request, response, chain) -> {
            if (securedMatcher.matches((HttpServletRequest) request)) {
                ((HttpServletResponse) response).sendError(HttpServletResponse.SC_FORBIDDEN);
            } else {
                chain.doFilter(request, response);
            }
        };
    }

    private static MockHttpServletRequest request(String pathInfo) {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/app/services" + pathInfo);
        request.setContextPath("/app");
        request.setServletPath("/services");
        request.setPathInfo(pathInfo);
        return request;
    }

    private static class RecordingServlet extends HttpServlet {

        private String path;

        @Override
        protected void service(HttpServletRequest request, HttpServletResponse response) throws ServletException, IOException {
            path = request.getServletPath() + request.getPathInfo();
        }
    }
}
