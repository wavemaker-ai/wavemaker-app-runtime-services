/*******************************************************************************
 * Copyright (C) 2025-2026 WaveMaker, Inc. All Rights Reserved.
 *
 * This software is the confidential and proprietary information of WaveMaker, Inc.
 * You shall not disclose such Confidential Information and shall use it only in accordance with the
 * terms of the source code license agreement you entered into with WaveMaker, Inc.
 ******************************************************************************/
package com.wavemaker.runtime.data.dialect;

import java.sql.Types;

import org.hibernate.boot.MetadataSources;
import org.hibernate.boot.registry.StandardServiceRegistry;
import org.hibernate.boot.registry.StandardServiceRegistryBuilder;
import org.hibernate.cfg.AvailableSettings;
import org.hibernate.type.descriptor.jdbc.TimestampJdbcType;
import org.hibernate.type.descriptor.jdbc.spi.JdbcTypeRegistry;
import org.junit.jupiter.api.Test;

import com.wavemaker.commons.CommonConstants;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

/**
 * The column types and JDBC types WaveMaker's {@link OracleDialect} gives in place of Hibernate's OracleDialect. Runs
 * without a database.
 */
class OracleDialectTest {

    /** Hibernate's OracleDialect, with its protected column types readable from here. */
    private static final class HibernateOracleDialect extends org.hibernate.dialect.OracleDialect {
        String type(int sqlTypeCode) {
            return columnType(sqlTypeCode);
        }
    }

    @Test
    void aBooleanIsStoredAsAChar() {
        assertEquals(Types.CHAR, new OracleDialect().getPreferredSqlTypeCodeForBoolean());
    }

    @Test
    void wavemakersDateTimeTypeIsADate() {
        assertEquals("date", new OracleDialect().columnType(CommonConstants.DATE_TIME_WM_TYPE_CODE));
    }

    @Test
    void aTimestampHasNoPrecision() {
        // Hibernate's OracleDialect gives the column's precision, timestamp(6) by default.
        assertEquals("timestamp($p)", new HibernateOracleDialect().type(Types.TIMESTAMP));
        assertEquals("timestamp", new OracleDialect().columnType(Types.TIMESTAMP));
    }

    @Test
    void everyOtherTypeIsHibernatesOracleType() {
        HibernateOracleDialect hibernate = new HibernateOracleDialect();
        OracleDialect dialect = new OracleDialect();
        for (int type : new int[]{Types.DATE, Types.TIME, Types.TIMESTAMP_WITH_TIMEZONE, Types.BOOLEAN, Types.CHAR,
            Types.VARCHAR, Types.BLOB, Types.DECIMAL}) {
            assertEquals(hibernate.type(type), dialect.columnType(type), "type " + type);
        }
    }

    @Test
    void oraclesTimestampWithTimeZoneCodesAreReadAsTimestamps() {
        StandardServiceRegistry registry = new StandardServiceRegistryBuilder()
            .applySetting(AvailableSettings.DIALECT, OracleDialect.class.getName())
            .applySetting(AvailableSettings.ALLOW_METADATA_ON_BOOT, false)
            .build();
        try {
            JdbcTypeRegistry jdbcTypes = new MetadataSources(registry).buildMetadata().getDatabase()
                .getTypeConfiguration().getJdbcTypeRegistry();
            assertSame(TimestampJdbcType.INSTANCE, jdbcTypes.getDescriptor(CommonConstants.TIMESTAMP_WITH_TIMEZONE_SQL_CODE));
            assertSame(TimestampJdbcType.INSTANCE,
                jdbcTypes.getDescriptor(CommonConstants.TIMESTAMP_WITH_LOCAL_TIMEZONE_SQL_CODE));
        } finally {
            StandardServiceRegistryBuilder.destroy(registry);
        }
    }
}
