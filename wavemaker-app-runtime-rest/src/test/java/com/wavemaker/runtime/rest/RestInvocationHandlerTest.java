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
package com.wavemaker.runtime.rest;

import java.io.ByteArrayInputStream;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpHeaders;
import org.springframework.web.util.DefaultUriBuilderFactory.EncodingMode;

import com.wavemaker.runtime.rest.exception.RestInvocationFailedException;
import com.wavemaker.runtime.rest.model.HttpRequestData;
import com.wavemaker.runtime.rest.model.HttpResponseDetails;
import com.wavemaker.runtime.rest.service.RestRuntimeService;

import feign.Headers;
import feign.Param;
import feign.RequestLine;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class RestInvocationHandlerTest {

    private final RestRuntimeService restRuntimeService = mock(RestRuntimeService.class);

    private final UserApi userApi = (UserApi) Proxy.newProxyInstance(getClass().getClassLoader(), new Class[]{UserApi.class},
        new RestInvocationHandler("users", restRuntimeService, EncodingMode.TEMPLATE_AND_VALUES));

    @Test
    public void resolvesPathQueryAndHeaderPlaceholders() {
        respond(200, "{\"name\":\"john\"}");

        User user = userApi.getUser("7", true, "secret");

        HttpRequestData httpRequestData = captureRequest("/users/{id}", "GET");
        assertEquals("7", httpRequestData.getPathVariablesMap().get("id"));
        assertEquals(List.of("true"), httpRequestData.getQueryParametersMap().get("active"));
        assertEquals(List.of("secret"), httpRequestData.getHttpHeaders().get("X-RapidAPI-Key"));
        assertEquals(List.of("application/json"), httpRequestData.getHttpHeaders().get(HttpHeaders.ACCEPT));
        assertEquals("john", user.getName());
    }

    @Test
    public void unresolvedHeaderPlaceholderIsSentAsWritten() {
        respond(200, "{}");

        userApi.getUser("7", null, null);

        HttpRequestData httpRequestData = captureRequest("/users/{id}", "GET");
        assertEquals(List.of("{apiKey}"), httpRequestData.getHttpHeaders().get("X-RapidAPI-Key"));
        assertNull(httpRequestData.getQueryParametersMap().get("active"));
    }

    @Test
    public void bodyIsSentAsJsonWithOneContentTypeHeader() throws Exception {
        respond(200, "");
        User user = new User();
        user.setName("john");

        userApi.create(user);

        HttpRequestData httpRequestData = captureRequest("/users", "POST");
        assertEquals(List.of("application/json"), httpRequestData.getHttpHeaders().get(HttpHeaders.CONTENT_TYPE));
        assertTrue(new String(httpRequestData.getRequestBody().readAllBytes(), StandardCharsets.UTF_8).contains("\"name\":\"john\""));
    }

    @Test
    public void formParamsAreSentUrlEncoded() throws Exception {
        respond(200, "");

        userApi.login("john", "p&ss");

        HttpRequestData httpRequestData = captureRequest("/login", "POST");
        assertTrue(httpRequestData.getHttpHeaders().getContentType().toString().startsWith("application/x-www-form-urlencoded"));
        assertEquals("username=john&password=p%26ss", new String(httpRequestData.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
    }

    @Test
    public void listResponseIsReadAsCollection() {
        respond(200, "[{\"name\":\"a\"},{\"name\":\"b\"}]");

        List<User> users = userApi.list();

        assertEquals(2, users.size());
        assertEquals("b", users.get(1).getName());
    }

    @Test
    public void errorStatusThrowsWithResponseBody() {
        respond(404, "not found");

        RestInvocationFailedException exception = assertThrows(RestInvocationFailedException.class, () -> userApi.getUser("7", null, null));

        assertEquals(404, exception.getStatusCode());
        assertEquals("not found", exception.getResponseBody());
    }

    private void respond(int statusCode, String body) {
        HttpResponseDetails responseDetails = new HttpResponseDetails();
        responseDetails.setStatusCode(statusCode);
        responseDetails.setBody(new ByteArrayInputStream(body.getBytes(StandardCharsets.UTF_8)));
        when(restRuntimeService.executeRestCall(any(), any(), any(), any(), any(), any())).thenReturn(responseDetails);
    }

    private HttpRequestData captureRequest(String path, String method) {
        ArgumentCaptor<HttpRequestData> captor = ArgumentCaptor.forClass(HttpRequestData.class);
        verify(restRuntimeService).executeRestCall(eq("users"), eq(path), eq(method), captor.capture(), any(), eq(EncodingMode.TEMPLATE_AND_VALUES));
        return captor.getValue();
    }

    public interface UserApi {

        @RequestLine("GET /users/{id}?active={active}")
        @Headers({"X-RapidAPI-Key: {apiKey}", "Accept: application/json"})
        User getUser(@Param("id") String id, @Param("active") Boolean active, @Param("apiKey") String apiKey);

        @RequestLine("POST /users")
        @Headers("Content-Type: application/json")
        void create(User user);

        @RequestLine("POST /login")
        @Headers("Content-Type: application/x-www-form-urlencoded")
        void login(@Param("username") String username, @Param("password") String password);

        @RequestLine("GET /users")
        @Headers("Accept: application/json")
        List<User> list();
    }

    public static class User {

        private String name;

        public String getName() {
            return name;
        }

        public void setName(String name) {
            this.name = name;
        }
    }
}
