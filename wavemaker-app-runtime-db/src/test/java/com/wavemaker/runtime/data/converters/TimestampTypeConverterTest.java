/*******************************************************************************
 * Copyright (C) 2025-2026 WaveMaker, Inc. All Rights Reserved.
 *
 * This software is the confidential and proprietary information of WaveMaker, Inc.
 * You shall not disclose such Confidential Information and shall use it only in accordance with the
 * terms of the source code license agreement you entered into with WaveMaker, Inc.
 ******************************************************************************/
package com.wavemaker.runtime.data.converters;

import java.sql.Timestamp;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
/**
 * The Oracle-specific branch of {@link TimestampTypeConverter#fromDbValue} (detecting a value whose canonical
 * class name is {@code oracle.sql.TIMESTAMP} via reflection) needs the real Oracle JDBC driver on the classpath
 * to exercise meaningfully - out of scope for this pass, which sticks to HSQLDB.
 */
class TimestampTypeConverterTest {

    private final TimestampTypeConverter converter = new TimestampTypeConverter();

    @Test
    void fromStringWithEpochMillisStringBuildsTimestamp() {
        assertEquals(new Timestamp(1700000000000L), converter.fromString("1700000000000"));
    }

    @Test
    void fromStringWithFormattedStringDelegatesToHibernateTimestampDescriptor() {
        assertEquals(Timestamp.valueOf("2023-12-01 10:15:30"), converter.fromString("2023-12-01 10:15:30.000"));
    }

    @Test
    void fromDbValueWithPlainTimestampIsUnchanged() {
        Timestamp timestamp = new Timestamp(1700000000000L);

        assertEquals(timestamp, converter.fromDbValue(timestamp));
    }

    @Test
    void fromDbValuePreservesMillisecondPrecisionRatherThanTruncatingToSeconds() {
        // Covers use-case-spec scenario "conv-timestamp-millisecond-precision". 1700000000123L has a non-zero
        // millisecond component (123ms) - truncating to seconds would silently lose it.
        Timestamp withMillis = new Timestamp(1700000000123L);

        Object result = converter.fromDbValue(withMillis);

        assertEquals(123_000_000, ((Timestamp) result).getNanos());
        assertEquals(1700000000123L, ((Timestamp) result).getTime());
    }

    @Test
    void aTimestampStringWithoutMillisecondsIsParsed() {
        // The timestamp type of Hibernate 5 only accepted "yyyy-MM-dd HH:mm:ss.SSS", so a filter value like
        // '2023-12-01 10:15:30' failed. The JDBC format and the ISO format are both parsed now.
        assertEquals(Timestamp.valueOf("2023-12-01 10:15:30"), converter.fromString("2023-12-01 10:15:30"));
        assertEquals(Timestamp.valueOf("2023-12-01 10:15:30"), converter.fromString("2023-12-01T10:15:30"));
    }

    // Hibernate 5 unwrapped any java.util.Date to the wanted kind; Hibernate 7's unwrap takes only its own kind. A
    // procedure parameter given another kind of date, for example a Timestamp for a DATE parameter, must still convert.

    @Test
    void toDbValueConvertsAnotherKindOfJavaUtilDateToSqlTimestamp() {
        long millis = 1700000000123L;
        for (java.util.Date given : new java.util.Date[]{new java.util.Date(millis), new java.sql.Date(millis),
            new java.sql.Time(millis), new java.sql.Timestamp(millis)}) {
            Object result = converter.toDbValue(given, java.sql.Timestamp.class);

            assertInstanceOf(java.sql.Timestamp.class, result, given.getClass().getName());
            assertEquals(millis, ((java.util.Date) result).getTime(), given.getClass().getName());
        }
    }

    @Test
    void toDbValueKeepsAValueOfTheOwnKindAndNull() {
        java.sql.Timestamp own = new java.sql.Timestamp(1700000000123L);

        assertSame(own, converter.toDbValue(own, java.sql.Timestamp.class));
        assertNull(converter.toDbValue(null, java.sql.Timestamp.class));
    }
}
