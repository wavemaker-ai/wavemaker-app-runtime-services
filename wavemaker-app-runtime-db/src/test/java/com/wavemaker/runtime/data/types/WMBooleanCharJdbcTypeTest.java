/*******************************************************************************
 * Copyright (C) 2026 WaveMaker, Inc. All Rights Reserved.
 *
 * This software is the confidential and proprietary information of WaveMaker, Inc.
 * You shall not disclose such Confidential Information and shall use it only in accordance with the
 * terms of the source code license agreement you entered into with WaveMaker, Inc.
 ******************************************************************************/
package com.wavemaker.runtime.data.types;

import org.hibernate.dialect.DB2Dialect;
import org.hibernate.dialect.Dialect;
import org.hibernate.dialect.HANADialect;
import org.hibernate.dialect.HSQLDialect;
import org.junit.jupiter.api.Test;

import com.wavemaker.runtime.data.dialect.MySQLDialect;
import com.wavemaker.runtime.data.dialect.OracleDialect;
import com.wavemaker.runtime.data.dialect.WMPostgresSQLDialect;
import com.wavemaker.runtime.data.dialect.WMRedshiftSQLDialect;
import com.wavemaker.runtime.data.dialect.WMSQLServerDialect;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * The characters {@link WMYesNoJdbcType}, {@link WMTrueFalseJdbcType} and their letters-only variants store on each
 * database, and how they read stored characters. Only HSQLDB, Postgres and MySQL run in the integration tests, so the
 * other dialects are checked here.
 */
class WMBooleanCharJdbcTypeTest {

    private static final WMYesNoJdbcType YES_NO = new WMYesNoJdbcType();
    private static final WMTrueFalseJdbcType TRUE_FALSE = new WMTrueFalseJdbcType();

    private static String stored(WMBooleanCharJdbcType type, Dialect dialect) {
        return "" + type.storedCharacter(true, dialect) + type.storedCharacter(false, dialect);
    }

    @Test
    void theWaveMakerOracleDialectStoresYOrNForBothTypes() {
        assertEquals("YN", stored(YES_NO, new OracleDialect()));
        assertEquals("YN", stored(TRUE_FALSE, new OracleDialect()));
    }

    @Test
    void hibernatesOracleDialectStoresOneOrZero() {
        assertEquals("10", stored(YES_NO, new org.hibernate.dialect.OracleDialect()));
        assertEquals("10", stored(TRUE_FALSE, new org.hibernate.dialect.OracleDialect()));
    }

    @Test
    void postgresAndRedshiftStoreTheLettersOfTheType() {
        for (Dialect dialect : new Dialect[] {new WMPostgresSQLDialect(), new WMRedshiftSQLDialect()}) {
            assertEquals("YN", stored(YES_NO, dialect));
            assertEquals("TF", stored(TRUE_FALSE, dialect));
        }
    }

    @Test
    void otherDatabasesStoreOneOrZero() {
        for (Dialect dialect : new Dialect[] {new MySQLDialect(), new HSQLDialect(), new WMSQLServerDialect(),
            new DB2Dialect(), new HANADialect()}) {
            assertEquals("10", stored(YES_NO, dialect), dialect.getClass().getName());
            assertEquals("10", stored(TRUE_FALSE, dialect), dialect.getClass().getName());
        }
    }

    @Test
    void theLettersOnlyTypesStoreTheirLettersOnEveryDatabase() {
        for (Dialect dialect : new Dialect[] {new MySQLDialect(), new OracleDialect(), new WMPostgresSQLDialect(),
            new WMSQLServerDialect(), new HSQLDialect()}) {
            assertEquals("YN", stored(new WMYesNoLettersJdbcType(), dialect), dialect.getClass().getName());
            assertEquals("TF", stored(new WMTrueFalseLettersJdbcType(), dialect), dialect.getClass().getName());
        }
    }

    @Test
    void everyStoredFormIsRead() {
        for (String yes : new String[] {"1", "Y", "y", "T", "t", " Y "}) {
            assertEquals(true, WMBooleanCharJdbcType.readValue(yes), yes);
        }
        for (String no : new String[] {"0", "N", "n", "F", "f"}) {
            assertEquals(false, WMBooleanCharJdbcType.readValue(no), no);
        }
        assertNull(WMBooleanCharJdbcType.readValue(null));
    }

    @Test
    void anUnknownStoredValueFails() {
        for (String unknown : new String[] {"X", "", "2", "yes"}) {
            assertThrows(IllegalArgumentException.class, () -> WMBooleanCharJdbcType.readValue(unknown), unknown);
        }
    }
}
