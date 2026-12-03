/*******************************************************************************
 * Copyright (C) 2025-2026 WaveMaker, Inc.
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
package com.wavemaker.runtime.data.util;

import java.sql.Date;
import java.time.LocalDateTime;
import java.util.List;

import org.hibernate.collection.spi.PersistentBag;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import com.wavemaker.runtime.commons.WMObjectMapper;

public class HibernateObjectMapperModuleProviderTest {

    @Test
    public void uninitializedLazyCollectionIsWrittenAsNull() throws Exception {
        // an uninitialized collection with no session would fail with LazyInitializationException without the module
        Parent parent = new Parent();
        parent.setChildren(new PersistentBag());
        String json = WMObjectMapper.getInstance().writeValueAsString(parent);
        Assertions.assertEquals("{\"children\":null}", json);
    }

    @Test
    public void wmDateSerializersStillApplyWithTheHibernateModule() throws Exception {
        Dated dated = new Dated();
        dated.setDate(Date.valueOf("2026-12-03"));
        dated.setDateTime(LocalDateTime.of(2026, 12, 3, 10, 15, 30));
        String json = WMObjectMapper.getInstance().writeValueAsString(dated);
        Assertions.assertEquals("{\"date\":\"2026-12-03\",\"dateTime\":\"2026-12-03T10:15:30\"}", json);
    }

    public static class Dated {

        private Date date;
        private LocalDateTime dateTime;

        public Date getDate() {
            return date;
        }

        public void setDate(Date date) {
            this.date = date;
        }

        public LocalDateTime getDateTime() {
            return dateTime;
        }

        public void setDateTime(LocalDateTime dateTime) {
            this.dateTime = dateTime;
        }
    }

    public static class Parent {

        private List<String> children;

        public List<String> getChildren() {
            return children;
        }

        public void setChildren(List<String> children) {
            this.children = children;
        }
    }
}
