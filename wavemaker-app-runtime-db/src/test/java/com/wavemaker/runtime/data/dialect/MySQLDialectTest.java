/*******************************************************************************
 * Copyright (C) 2025-2026 WaveMaker, Inc. All Rights Reserved.
 *
 * This software is the confidential and proprietary information of WaveMaker, Inc.
 * You shall not disclose such Confidential Information and shall use it only in accordance with the
 * terms of the source code license agreement you entered into with WaveMaker, Inc.
 ******************************************************************************/
package com.wavemaker.runtime.data.dialect;

import java.sql.Types;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import com.wavemaker.commons.CommonConstants;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The column types WaveMaker's {@link MySQLDialect}, and {@link GTMDialect} built on it, give hbm2ddl and casts, in
 * place of Hibernate's MySQLDialect. Runs without a database; DataServiceBeansRegistrarMySqlIntegrationTest checks the
 * columns hbm2ddl creates with them on MySQL.
 */
class MySQLDialectTest {

    /** Hibernate's MySQLDialect, with its protected column types readable from here. */
    private static final class HibernateMySqlDialect extends org.hibernate.dialect.MySQLDialect {
        String type(int sqlTypeCode) {
            return columnType(sqlTypeCode);
        }
    }

    private static MySQLDialect dialect(String name) {
        return "GTMDialect".equals(name) ? new GTMDialect() : new MySQLDialect();
    }

    @ParameterizedTest
    @ValueSource(strings = {"MySQLDialect", "GTMDialect"})
    void aTimestampIsAMySqlTimestampNotADatetime(String name) {
        // Hibernate's MySQLDialect makes it a datetime with the column's precision, datetime(6) by default.
        assertEquals("datetime($p)", new HibernateMySqlDialect().type(Types.TIMESTAMP));
        assertEquals("timestamp", dialect(name).columnType(Types.TIMESTAMP));
    }

    @ParameterizedTest
    @ValueSource(strings = {"MySQLDialect", "GTMDialect"})
    void wavemakersDateTimeTypeIsADatetime(String name) {
        assertEquals("datetime", dialect(name).columnType(CommonConstants.DATE_TIME_WM_TYPE_CODE));
    }

    @ParameterizedTest
    @ValueSource(strings = {"MySQLDialect", "GTMDialect"})
    void everyOtherTypeIsHibernatesMySqlType(String name) {
        HibernateMySqlDialect hibernate = new HibernateMySqlDialect();
        for (int type : new int[]{Types.DATE, Types.TIME, Types.TIMESTAMP_WITH_TIMEZONE, Types.BOOLEAN,
            Types.VARCHAR, Types.BLOB, Types.DECIMAL}) {
            assertEquals(hibernate.type(type), dialect(name).columnType(type), "type " + type);
        }
    }
}
