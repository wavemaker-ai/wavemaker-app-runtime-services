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
package com.wavemaker.runtime.data.export;

import java.io.Serializable;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.wavemaker.runtime.commons.file.model.ExportType;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ExportOptionsStrategyTest {

    @Test
    void exportingAllFieldsLeavesOutStaticFields() {
        // Static fields have no getter and are not row data: as columns they failed the export with a
        // NullPointerException when the row was read.
        ExportOptionsStrategy strategy = new ExportOptionsStrategy(new ExportOptions(ExportType.CSV),
            HandWrittenEntity.class);

        assertEquals(List.of("Name"), strategy.getDisplayNames());
        assertEquals(List.of("Alice"), strategy.readRowData(new HandWrittenEntity("Alice")));
    }

    private static class HandWrittenEntity implements Serializable {
        private static final long serialVersionUID = 1L;
        private static final String DEFAULT_NAME = "unknown";

        private final String name;

        private HandWrittenEntity(String name) {
            this.name = name;
        }

        public String getName() {
            return name;
        }
    }
}
