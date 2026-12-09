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
package com.wavemaker.runtime.security.provider.opaque;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Base64;

import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.server.resource.introspection.OpaqueTokenIntrospector;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestTemplate;

import com.wavemaker.app.security.models.config.opaque.OpaqueTokenProviderConfig;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

public class OpaqueTokenSecurityProviderConfigurationTest {

    private static final String INTROSPECTION_URL = "https://idp.example.com/introspect";

    @Test
    public void introspectionSendsTheClientSecretAsConfigured() {
        OpaqueTokenProviderConfig providerConfig = new OpaqueTokenProviderConfig();
        providerConfig.setIntrospectionUrl(INTROSPECTION_URL);
        providerConfig.setClientId("client");
        providerConfig.setClientSecret("ab+c/d=");
        OpaqueTokenSecurityProviderConfiguration configuration = Mockito.spy(new OpaqueTokenSecurityProviderConfiguration());
        Mockito.doReturn(providerConfig).when(configuration).opaqueTokenProviderConfig();
        OpaqueTokenIntrospector introspector = configuration.nimbusOpaqueTokenIntrospector();

        MockRestServiceServer server = MockRestServiceServer.bindTo((RestTemplate) ReflectionTestUtils.getField(introspector, "restOperations"))
            .build();
        server.expect(request -> assertEquals(URI.create(INTROSPECTION_URL), request.getURI()))
            .andExpect(request -> assertEquals("Basic " + Base64.getEncoder().encodeToString("client:ab+c/d=".getBytes(StandardCharsets.UTF_8)),
                request.getHeaders().getFirst(HttpHeaders.AUTHORIZATION)))
            .andRespond(withSuccess("{\"active\":true,\"sub\":\"user1\"}", MediaType.APPLICATION_JSON));

        introspector.introspect("token");

        server.verify();
    }
}
