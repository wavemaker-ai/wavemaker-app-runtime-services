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

import com.wavemaker.commons.json.JSONUtils;

import tools.jackson.databind.json.JsonMapper;

import static org.junit.jupiter.api.Assertions.assertEquals;

public class RoleTest {

    private static final String ROLE_JSON = "{\"name\":\"admin\",\"description\":\"Admins\",\"roleConfig\":{\"landingPage\":\"Dashboard\"}}";

    @Test
    public void readsTheLandingPageThroughJsonUtils() {
        assertEquals("Dashboard", JSONUtils.toObject(ROLE_JSON, Role.class).getRoleConfig().getLandingPage());
    }

    @Test
    public void readsTheLandingPageWithJackson3Defaults() {
        Role role = JsonMapper.builder().build().readValue(ROLE_JSON, Role.class);

        assertEquals("Dashboard", role.getRoleConfig().getLandingPage());
    }

    @Test
    public void keepsTheLandingPageOnARoundTrip() {
        Role role = JSONUtils.toObject(ROLE_JSON, Role.class);

        assertEquals(role, JSONUtils.toObject(JSONUtils.toJSON(role), Role.class));
    }
}
