/*******************************************************************************
 * Copyright (C) 2025-2026 WaveMaker, Inc. All Rights Reserved.
 *
 * This software is the confidential and proprietary information of WaveMaker, Inc.
 * You shall not disclose such Confidential Information and shall use it only in accordance with the
 * terms of the source code license agreement you entered into with WaveMaker, Inc.
 ******************************************************************************/
package com.wavemaker.runtime.data.converters;

import java.sql.Date;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

class DateTypeConverterTest {

    private final DateTypeConverter converter = new DateTypeConverter();

    @Test
    void fromDbValueRoundTripsThroughAJavaUtilDateWithoutShiftingTheEpochMillis() {
        // Covers use-case-spec scenario "conv-date-no-timezone-shift". fromDbValue delegates to
        // HibernateBackedJavaTypeConverter -> DateType's JavaTypeDescriptor.wrap, which simply copies the epoch
        // millis into a new java.util.Date - no timezone arithmetic is involved.
        java.sql.Date original = new java.sql.Date(1700000000000L);

        Object wrapped = converter.fromDbValue(original);

        assertInstanceOf(java.util.Date.class, wrapped);
        assertEquals(original.getTime(), ((java.util.Date) wrapped).getTime());
    }

    @Test
    void fromStringWithEpochMillisStringBuildsSqlDate() {
        Object result = converter.fromString("1700000000000");

        assertInstanceOf(Date.class, result);
        assertEquals(new Date(1700000000000L), result);
    }

    @Test
    void fromStringWithYyyyMmDdStringDelegatesToWMDateDeSerializer() {
        Object result = converter.fromString("2023-12-01");

        assertInstanceOf(Date.class, result);
        // java.sql.Date.toString() always renders as "yyyy-MM-dd" in the JVM's default timezone, the same one
        // WMDateDeSerializer parsed it in - a timezone-independent way to assert the round trip.
        assertEquals("2023-12-01", result.toString());
    }

    // Known bug (runtime-db-tests/all-digits-date-read-as-epoch-millis): any all-digits string is taken as epoch
    // milliseconds, so "20231201" (yyyyMMdd) becomes a date in 1970. Fails until the bug is fixed.
    @Tag("known-bug")
    @Test
    void anAllDigitsYyyyMmDdDateStringIsReadAsThatDate() {
        Object result = converter.fromString("20231201");

        assertInstanceOf(Date.class, result);
        assertEquals("2023-12-01", result.toString());
    }

    // Hibernate 5 unwrapped any java.util.Date to the wanted kind; Hibernate 7's unwrap takes only its own kind. A
    // procedure parameter given another kind of date, for example a Timestamp for a DATE parameter, must still convert.

    @Test
    void toDbValueConvertsAnotherKindOfJavaUtilDateToSqlDate() {
        long millis = 1700000000123L;
        for (java.util.Date given : new java.util.Date[]{new java.util.Date(millis), new java.sql.Date(millis),
            new java.sql.Time(millis), new java.sql.Timestamp(millis)}) {
            Object result = converter.toDbValue(given, java.sql.Date.class);

            assertInstanceOf(java.sql.Date.class, result, given.getClass().getName());
            // a DATE keeps its day and a TIME its time of day (the driver reads no more), which is what the sql type prints
            assertEquals(new java.sql.Date(millis).toString(), result.toString(), given.getClass().getName());
        }
    }

    @Test
    void toDbValueKeepsAValueOfTheOwnKindAndNull() {
        java.sql.Date own = new java.sql.Date(1700000000123L);

        assertSame(own, converter.toDbValue(own, java.sql.Date.class));
        assertNull(converter.toDbValue(null, java.sql.Date.class));
    }
}
