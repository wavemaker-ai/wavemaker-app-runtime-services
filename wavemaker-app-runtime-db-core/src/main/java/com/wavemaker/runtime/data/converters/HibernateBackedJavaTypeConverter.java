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

import org.hibernate.type.descriptor.java.JavaType;

/**
 * @author <a href="mailto:dilip.gundu@wavemaker.com">Dilip Kumar</a>
 * @since 12/1/17
 */
public class HibernateBackedJavaTypeConverter implements JavaTypeConverter {

    private final JavaType<Object> descriptor;

    @SuppressWarnings("unchecked")
    public HibernateBackedJavaTypeConverter(final JavaType<?> descriptor) {
        this.descriptor = (JavaType<Object>) descriptor;
    }

    @Override
    public Object fromString(final String value) {
        return descriptor.fromString(value);
    }

    @Override
    public Object fromDbValue(final Object value) {
        return descriptor.wrap(value, null);
    }

    @SuppressWarnings("unchecked")
    @Override
    public Object toDbValue(final Object value, Class<?> toType) {
        return descriptor.unwrap(value, toType, null);
    }

    /**
     * Prepares a date for the JDBC driver, whatever kind of date it is.
     * <p>
     * Example: a Timestamp is given for a DATE parameter. Hibernate 5 turned it into a java.sql.Date. Hibernate 7 accepts
     * only the kind of the type itself (a java.sql.Date for DATE) and throws a ClassCastException for any other kind.
     * <p>
     * So a date (a Timestamp, a Time, a java.sql.Date or a java.util.Date) is first turned into the kind of this type,
     * which Hibernate 7 does accept, and then handed to Hibernate. Any other value is handed over as it is.
     * <p>
     * It calls the descriptor, not {@link #toDbValue}: the date converters override {@code toDbValue} to call this method,
     * so calling it again would never end.
     */
    protected Object toDbValueOfAnyDate(final Object value, final Class<?> toType) {
        Object ownKind = value;
        if (value instanceof java.util.Date) {
            ownKind = fromDbValue(value);
        }
        return descriptor.unwrap(ownKind, toType, null);
    }
}
