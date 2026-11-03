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
package com.wavemaker.runtime.commons;

import java.util.List;
import java.util.ServiceConfigurationError;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.module.SimpleModule;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class WMObjectMapperModuleProviderTest {

    @Test
    public void skipsProviderWhoseOptionalLibraryIsMissing() {
        JsonMapper.Builder builder = JsonMapper.builder();
        List<WMObjectMapperModuleProvider> providers = List.of(
            () -> {
                throw new NoClassDefFoundError("tools/jackson/datatype/hibernate7/Hibernate7Module");
            },
            () -> new SimpleModule("available"));

        assertDoesNotThrow(() -> WMObjectMapper.addProviderModules(builder, providers.iterator()));
        assertTrue(builder.build().registeredModules().stream().anyMatch(module -> "available".equals(module.getRegistrationId())));
    }

    @Test
    public void failsOnProviderMissingANonOptionalClass() {
        List<WMObjectMapperModuleProvider> providers = List.of(() -> {
            throw new NoClassDefFoundError("com/example/Missing");
        });

        assertThrows(NoClassDefFoundError.class, () -> WMObjectMapper.addProviderModules(JsonMapper.builder(), providers.iterator()));
    }

    @Test
    public void failsOnBrokenProvider() {
        List<WMObjectMapperModuleProvider> providers = List.of(() -> {
            throw new ServiceConfigurationError("Provider com.example.Broken could not be instantiated", new IllegalStateException());
        });

        assertThrows(ServiceConfigurationError.class, () -> WMObjectMapper.addProviderModules(JsonMapper.builder(), providers.iterator()));
    }
}
