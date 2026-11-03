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
package com.wavemaker.runtime.rest.processor.data;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.util.LinkedMultiValueMap;

import com.wavemaker.runtime.rest.model.HttpRequestData;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class XWMPrefixDataProcessorTest {

    private final XWMPrefixDataProcessor processor = new XWMPrefixDataProcessor();

    @Test
    public void prefixedHeaderReplacesTheHeaderItNames() {
        HttpRequestData httpRequestData = httpRequestData();
        httpRequestData.getHttpHeaders().add(HttpHeaders.AUTHORIZATION, "Basic browser");
        httpRequestData.getHttpHeaders().add("X-WM-Authorization", "Bearer token");
        httpRequestData.getHttpHeaders().add("x-wm-X-Tenant", "t1");
        httpRequestData.getHttpHeaders().add("x-wm-X-Tenant", "t2");
        httpRequestData.getHttpHeaders().add("Accept", "application/json");

        process(httpRequestData);

        HttpHeaders headers = httpRequestData.getHttpHeaders();
        assertEquals(List.of("Bearer token"), headers.get(HttpHeaders.AUTHORIZATION));
        assertEquals(List.of("t1", "t2"), headers.get("X-Tenant"));
        assertEquals(List.of("application/json"), headers.get("Accept"));
        assertNull(headers.get("X-WM-Authorization"));
        assertNull(headers.get("x-wm-X-Tenant"));
    }

    @Test
    public void bareXWMPrefixHeaderIsKept() {
        HttpRequestData httpRequestData = httpRequestData();
        httpRequestData.getHttpHeaders().add("X-WM-", "value");

        process(httpRequestData);

        assertEquals(List.of("value"), httpRequestData.getHttpHeaders().get("X-WM-"));
    }

    @Test
    public void prefixedQueryParamsBecomeHeadersForFormPosts() {
        HttpRequestData httpRequestData = httpRequestData();
        httpRequestData.getHttpHeaders().setContentType(MediaType.parseMediaType("application/x-www-form-urlencoded;charset=UTF-8"));
        httpRequestData.getQueryParametersMap().add("X-WM-Authorization", "Bearer token");
        httpRequestData.getQueryParametersMap().add("page", "1");

        process(httpRequestData);

        assertEquals(List.of("Bearer token"), httpRequestData.getHttpHeaders().get(HttpHeaders.AUTHORIZATION));
        assertFalse(httpRequestData.getQueryParametersMap().containsKey("X-WM-Authorization"));
        assertEquals(List.of("1"), httpRequestData.getQueryParametersMap().get("page"));
    }

    @Test
    public void prefixedQueryParamsStayForOtherContentTypes() {
        HttpRequestData httpRequestData = httpRequestData();
        httpRequestData.getHttpHeaders().setContentType(MediaType.APPLICATION_JSON);
        httpRequestData.getQueryParametersMap().add("X-WM-Authorization", "Bearer token");

        process(httpRequestData);

        assertTrue(httpRequestData.getQueryParametersMap().containsKey("X-WM-Authorization"));
        assertNull(httpRequestData.getHttpHeaders().get(HttpHeaders.AUTHORIZATION));
    }

    private void process(HttpRequestData httpRequestData) {
        processor.process(new HttpRequestDataProcessorContext(null, httpRequestData));
    }

    private HttpRequestData httpRequestData() {
        HttpRequestData httpRequestData = new HttpRequestData();
        httpRequestData.setHttpHeaders(new HttpHeaders());
        httpRequestData.setQueryParametersMap(new LinkedMultiValueMap<>());
        return httpRequestData;
    }
}
