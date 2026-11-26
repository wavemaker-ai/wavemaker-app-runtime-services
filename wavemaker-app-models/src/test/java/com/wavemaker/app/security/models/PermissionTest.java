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
package com.wavemaker.app.security.models;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.json.JsonMapper;

import static org.junit.jupiter.api.Assertions.assertEquals;

public class PermissionTest {

    private final JsonMapper jackson3DefaultsMapper = JsonMapper.builder().build();

    @Test
    public void writesTheConstantNameWithJackson3Defaults() {
        for (Permission permission : Permission.values()) {
            assertEquals("\"" + permission.name() + "\"", jackson3DefaultsMapper.writeValueAsString(permission));
        }
    }

    @Test
    public void readsTheConstantNameWithJackson3Defaults() {
        for (Permission permission : Permission.values()) {
            assertEquals(permission, jackson3DefaultsMapper.readValue("\"" + permission.name() + "\"", Permission.class));
        }
    }

    @Test
    public void readsAnInterceptUrlEntryWrittenBy1211() {
        SecurityInterceptUrlEntry entry = jackson3DefaultsMapper.readValue(
            "{\"urlPattern\":\"/services/**\",\"permission\":\"Authenticated\"}", SecurityInterceptUrlEntry.class);

        assertEquals(Permission.Authenticated, entry.getPermission());
        assertEquals("{\"httpMethod\":null,\"permission\":\"Authenticated\",\"roles\":null,\"urlPattern\":\"/services/**\"}",
            jackson3DefaultsMapper.writeValueAsString(entry));
    }

    @Test
    public void keepsTheSecurityExpressionInToString() {
        assertEquals("permitAll", Permission.PermitAll.toString());
        assertEquals("isAuthenticated()", Permission.Authenticated.toString());
        assertEquals("role", Permission.Role.toString());
    }
}
