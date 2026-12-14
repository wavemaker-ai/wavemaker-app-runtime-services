/*******************************************************************************
 * Copyright (C) 2025-2026 WaveMaker, Inc. All Rights Reserved.
 *
 * This software is the confidential and proprietary information of WaveMaker, Inc.
 * You shall not disclose such Confidential Information and shall use it only in accordance with the
 * terms of the source code license agreement you entered into with WaveMaker, Inc.
 ******************************************************************************/
package com.wavemaker.runtime.data.dialect;

import java.sql.Types;

import org.hibernate.dialect.SQLServerDialect;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import com.wavemaker.commons.CommonConstants;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The column types WaveMaker's {@link WMSQLServerDialect}, and {@link WMSQLServer2008Dialect} kept for older apps, give
 * in place of Hibernate's SQLServerDialect. Runs without a database.
 */
class WMSQLServerDialectTest {

    /** Hibernate's SQLServerDialect, with its protected column types readable from here. */
    private static final class HibernateSqlServerDialect extends SQLServerDialect {
        String type(int sqlTypeCode) {
            return columnType(sqlTypeCode);
        }
    }

    private static WMSQLServerDialect dialect(String name) {
        return "WMSQLServer2008Dialect".equals(name) ? new WMSQLServer2008Dialect() : new WMSQLServerDialect();
    }

    @ParameterizedTest
    @ValueSource(strings = {"WMSQLServerDialect", "WMSQLServer2008Dialect"})
    void aCharIsOneNationalCharacter(String name) {
        assertEquals("nchar(1)", dialect(name).columnType(Types.CHAR));
    }

    @ParameterizedTest
    @ValueSource(strings = {"WMSQLServerDialect", "WMSQLServer2008Dialect"})
    void wavemakersDateTimeTypeIsADatetime(String name) {
        assertEquals("datetime", dialect(name).columnType(CommonConstants.DATE_TIME_WM_TYPE_CODE));
    }

    @ParameterizedTest
    @ValueSource(strings = {"WMSQLServerDialect", "WMSQLServer2008Dialect"})
    void everyOtherTypeIsHibernatesSqlServerType(String name) {
        HibernateSqlServerDialect hibernate = new HibernateSqlServerDialect();
        for (int type : new int[]{Types.DATE, Types.TIME, Types.TIMESTAMP, Types.TIMESTAMP_WITH_TIMEZONE,
            Types.BOOLEAN, Types.VARCHAR, Types.NCHAR, Types.BLOB, Types.DECIMAL}) {
            assertEquals(hibernate.type(type), dialect(name).columnType(type), "type " + type);
        }
    }
}
