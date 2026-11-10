/*******************************************************************************
 * Copyright (C) 2025-2026 WaveMaker, Inc. All Rights Reserved.
 *
 * This software is the confidential and proprietary information of WaveMaker, Inc.
 * You shall not disclose such Confidential Information and shall use it only in accordance with the
 * terms of the source code license agreement you entered into with WaveMaker, Inc.
 ******************************************************************************/
package com.wavemaker.runtime.data.converters;

import java.sql.Time;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

class TimeTypeConverterTest {

    private final TimeTypeConverter converter = new TimeTypeConverter();

    @Test
    void fromStringWithEpochMillisStringBuildsSqlTime() {
        Object result = converter.fromString("1700000000000");

        assertInstanceOf(Time.class, result);
        assertEquals(new Time(1700000000000L), result);
    }

    @Test
    void fromStringWithHhMmSsStringDelegatesToWMDateDeSerializer() {
        Object result = converter.fromString("10:15:30");

        assertInstanceOf(Time.class, result);
        assertEquals("10:15:30", result.toString());
    }

    // Hibernate 5 unwrapped any java.util.Date to the wanted kind; Hibernate 7's unwrap takes only its own kind. A
    // procedure parameter given another kind of date, for example a Timestamp for a DATE parameter, must still convert.

    @Test
    void toDbValueConvertsAnotherKindOfJavaUtilDateToSqlTime() {
        long millis = 1700000000123L;
        for (java.util.Date given : new java.util.Date[]{new java.util.Date(millis), new java.sql.Date(millis),
            new java.sql.Time(millis), new java.sql.Timestamp(millis)}) {
            Object result = converter.toDbValue(given, java.sql.Time.class);

            assertInstanceOf(java.sql.Time.class, result, given.getClass().getName());
            // a DATE keeps its day and a TIME its time of day (the driver reads no more), which is what the sql type prints
            assertEquals(new java.sql.Time(millis).toString(), result.toString(), given.getClass().getName());
        }
    }

    @Test
    void toDbValueKeepsAValueOfTheOwnKindAndNull() {
        java.sql.Time own = new java.sql.Time(1700000000123L);

        assertSame(own, converter.toDbValue(own, java.sql.Time.class));
        assertNull(converter.toDbValue(null, java.sql.Time.class));
    }
}
