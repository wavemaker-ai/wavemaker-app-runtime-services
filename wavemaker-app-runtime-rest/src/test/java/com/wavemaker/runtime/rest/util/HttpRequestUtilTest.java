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
package com.wavemaker.runtime.rest.util;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import jakarta.servlet.ServletOutputStream;
import jakarta.servlet.WriteListener;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Assertions;

import static org.junit.jupiter.api.Assertions.*;
import org.mockito.Mockito;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;

import com.wavemaker.commons.WMRuntimeException;
import com.wavemaker.runtime.rest.model.HttpResponseDetails;
import com.wavemaker.runtime.rest.model.Message;

public class HttpRequestUtilTest {
    private static final String CONTEXT_PATH = "HelloServlet";
    private static final String COM_WM_EMPTY_OBJECT = "com.wavemaker.runtime.empty.object";
    private final String INPUTSTREAM_PATH = "/com/wavemaker/runtime/util/HttpRequestBody";
    private final String REQUEST_URL = "http://localhost:8080/HelloServlet/login";

    @Test
    public void messageParseTest() {
        Assertions.assertNotNull(HttpRequestUtils.getFormMessage(getDetailMap()));
        Assertions.assertNotNull(HttpRequestUtils.getMultipartMessage(getMultiValueMapMap()));
    }

    @Test
    public void writeResponseKeepsEveryValueOfARepeatedHeader() throws IOException {
        HttpResponseDetails httpResponseDetails = new HttpResponseDetails();
        httpResponseDetails.setStatusCode(200);
        httpResponseDetails.getHeaders().add("Set-Cookie", "a=1");
        httpResponseDetails.getHeaders().add("Set-Cookie", "b=2");
        HttpServletResponse httpServletResponse = Mockito.mock(HttpServletResponse.class);

        HttpRequestUtils.writeResponse(httpResponseDetails, httpServletResponse);

        Mockito.verify(httpServletResponse).setHeader("Set-Cookie", "a=1");
        Mockito.verify(httpServletResponse).addHeader("Set-Cookie", "b=2");
    }

    @Test
    public void formMessageWritesNonStringValuesAsStrings() throws IOException {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("count", 5);
        map.put("active", true);
        map.put("name", "a b");

        Message message = HttpRequestUtils.getFormMessage(map);

        assertEquals("count=5&active=true&name=a+b", new String(message.getInputStream().readAllBytes(), StandardCharsets.UTF_8));
        assertEquals(MediaType.APPLICATION_FORM_URLENCODED, message.getHttpHeaders().getContentType());
    }

    @Test
    public void multipartMessageWritesEachValueAsAPart() throws IOException {
        Message message = HttpRequestUtils.getMultipartMessage(getMultiValueMapMap());

        MediaType contentType = message.getHttpHeaders().getContentType();
        assertTrue(MediaType.MULTIPART_FORM_DATA.isCompatibleWith(contentType), String.valueOf(contentType));
        String boundary = contentType.getParameter("boundary");
        assertNotNull(boundary);
        String body = new String(message.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        assertEquals("--" + boundary + "\r\nContent-Disposition: form-data; name=\"key\"\r\nContent-Length: 1\r\n\r\na\r\n--" + boundary + "--\r\n", body);
    }

    @Test
    public void jsonMessageTest() {
        try {
            HttpRequestUtils.getJsonMessage("");
            Assertions.fail("Should throw exception");
        } catch (WMRuntimeException e) {
            Assertions.assertEquals(COM_WM_EMPTY_OBJECT, e.getMessageResourceHolder().getMessageResource().getMessageKey());
        }
        try {
            Assertions.assertNotNull(HttpRequestUtils.getJsonMessage("name"));
        } catch (WMRuntimeException e) {
            Assertions.assertEquals(COM_WM_EMPTY_OBJECT, e.getMessageResourceHolder().getMessageResource().getMessageKey());
        }
    }

    private HttpServletRequest getHttpServletRequest() {
        final HttpServletRequest request = Mockito.mock(HttpServletRequest.class);
        Mockito.when(request.getCookies()).thenReturn(new Cookie[0]);
        Mockito.when(request.getRequestURL()).thenReturn(new StringBuffer(REQUEST_URL));
        Mockito.when(request.getContextPath()).thenReturn(CONTEXT_PATH);
        Mockito.when(request.getHeader("X-Requested-With")).thenReturn("XMLHttpRequest");
        return request;
    }

    private static ServletOutputStream getServletOutputStream() {
        return new ServletOutputStream() {
            @Override
            public boolean isReady() {
                return false;
            }

            @Override
            public void setWriteListener(WriteListener writeListener) {
            }

            @Override
            public void write(int b) throws IOException {
            }
        };
    }

    private HttpResponseDetails getHttpResponseDetails(HttpServletResponse response) {
        HttpResponseDetails httpResponseDetails = new HttpResponseDetails();
        httpResponseDetails.setStatusCode(200);
        httpResponseDetails.setHeaders(getHttpHeaders());
        InputStream resourceAsStream = this.getClass().getResourceAsStream(INPUTSTREAM_PATH);
        httpResponseDetails.setBody(resourceAsStream);
        return httpResponseDetails;
    }

    private static HttpHeaders getHttpHeaders() {
        List<String> listHttp = new ArrayList<>();
        listHttp.add("a");
        HttpHeaders httpHeaders = new HttpHeaders();
        httpHeaders.add("a1", "a1");
        httpHeaders.put("MapHttp", listHttp);
        return httpHeaders;
    }

    private static Map<String, Object> getDetailMap() {
        Map<String, Object> map = new HashMap<>();
        map.put("AGE", "Age");
        map.put("COOKIE", "COOKIE");
        return map;
    }

    private static MultiValueMap getMultiValueMapMap() {
        MultiValueMap<String, Object> mMap = new LinkedMultiValueMap<>();
        List<Object> listHttp = new ArrayList<>();
        listHttp.add("a");
        mMap.put("key", listHttp);
        return mMap;
    }
}
