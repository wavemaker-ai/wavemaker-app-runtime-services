/*******************************************************************************
 * Copyright (C) 2025-2026 WaveMaker, Inc. All Rights Reserved.
 *
 * This software is the confidential and proprietary information of WaveMaker, Inc.
 * You shall not disclose such Confidential Information and shall use it only in accordance with the
 * terms of the source code license agreement you entered into with WaveMaker, Inc.
 ******************************************************************************/
package com.wavemaker.runtime.data.dialect;

import java.sql.Types;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

/**
 * WaveMaker's {@link WMRedshiftSQLDialect} reads a generated id with {@link WMRedshiftIdentityColumnSupport}, because
 * Redshift has no sequence behind an identity column for Hibernate's PostgreSQL currval query. Runs without a database.
 */
class WMRedshiftSQLDialectTest {

    @Test
    void theDialectUsesTheRedshiftIdentityColumnSupport() {
        assertInstanceOf(WMRedshiftIdentityColumnSupport.class, new WMRedshiftSQLDialect().getIdentityColumnSupport());
    }

    @Test
    void theGeneratedIdIsTheHighestIdOfTheTable() {
        assertEquals("select max(id) from employee",
            new WMRedshiftSQLDialect().getIdentityColumnSupport().getIdentitySelectString("employee", "id", Types.BIGINT));
    }
}
