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
package com.wavemaker.runtime.data.converters;

import java.sql.Time;
import java.time.LocalDate;
import java.time.OffsetTime;

import org.hibernate.type.descriptor.java.JdbcTimeJavaType;

import com.wavemaker.commons.json.deserializer.WMDateDeSerializer;

/**
 * @author <a href="mailto:dilip.gundu@wavemaker.com">Dilip Kumar</a>
 * @since 12/1/17
 */
public class TimeTypeConverter extends HibernateBackedJavaTypeConverter {

    public TimeTypeConverter() {
        super(JdbcTimeJavaType.INSTANCE);
    }

    @Override
    public Object fromString(final String value) {
        final Object numberValue = ConverterUtil.toLongIfPossible(value);

        if (numberValue instanceof Long) {
            return new Time(((Long) numberValue));
        } else {
            return WMDateDeSerializer.getDate(value);
        }
    }

    @Override
    public Object fromDbValue(final Object value) {
        if (value instanceof OffsetTime offsetTime) {
            // a native query reads a PostgreSQL timetz column as an OffsetTime, which the Hibernate time type cannot
            // wrap; a java.sql.Time holds its time of day on 1970-01-01
            return new Time(offsetTime.atDate(LocalDate.EPOCH).toInstant().toEpochMilli());
        }
        return super.fromDbValue(value);
    }

    @Override
    public Object toDbValue(final Object value, final Class<?> toType) {
        return toDbValueOfAnyDate(value, toType);
    }
}
