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
package com.wavemaker.runtime.security;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.InsufficientAuthenticationException;

import static com.wavemaker.runtime.security.SecurityConstants.SESSION_NOT_FOUND;
import static com.wavemaker.runtime.security.SecurityConstants.X_WM_LOGIN_ERROR_MESSAGE;
import static org.junit.jupiter.api.Assertions.assertEquals;

public class WMAuthenticationEntryPointTest {

    private final WMAuthenticationEntryPoint entryPoint = new WMAuthenticationEntryPoint("/index.html");

    @Test
    public void redirectsBrowserNavigationToARelativeLoginPage() throws Exception {
        MockHttpServletRequest request = request("navigate", "document");
        MockHttpServletResponse response = new MockHttpServletResponse();

        entryPoint.commence(request, response, new InsufficientAuthenticationException("login required"));

        assertEquals(302, response.getStatus());
        assertEquals("/myapp/index.html", response.getHeader("Location"));
    }

    @Test
    public void rejectsApiCallsWithoutRedirecting() throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();

        entryPoint.commence(request("cors", "empty"), response, new InsufficientAuthenticationException("login required"));

        assertEquals(401, response.getStatus());
        assertEquals(SESSION_NOT_FOUND, response.getHeader(X_WM_LOGIN_ERROR_MESSAGE));
    }

    private static MockHttpServletRequest request(String fetchMode, String fetchDest) {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/myapp/pages/Main");
        request.setScheme("http");
        request.setServerName("app-pod-1.internal");
        request.setServerPort(8080);
        request.setContextPath("/myapp");
        request.addHeader("Sec-Fetch-Mode", fetchMode);
        request.addHeader("Sec-Fetch-Dest", fetchDest);
        return request;
    }
}
