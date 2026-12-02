/*******************************************************************************
 * Copyright (C) 2025-2026 WaveMaker, Inc. All Rights Reserved.
 *
 * This software is the confidential and proprietary information of WaveMaker, Inc.
 * You shall not disclose such Confidential Information and shall use it only in accordance with the
 * terms of the source code license agreement you entered into with WaveMaker, Inc.
 ******************************************************************************/
package com.wavemaker.runtime.data.support;

import org.hibernate.dialect.PostgreSQLDialect;

import com.wavemaker.runtime.data.dialect.WMHSQLDialect;

/**
 * The test databases' dialects, each given the one statement Hibernate's "guid" id generator runs to get a new id.
 * Studio offers its UNIQUE_ID generator only for SQL Server (GeneratorTypeMappingFactory), whose dialect answers
 * "select newid()"; WMHSQLDialect and PostgreSQLDialect have none and throw UnsupportedOperationException. Nothing
 * else differs from the production dialects. Postgres is Hibernate's PostgreSQLDialect, the one Studio writes for a
 * Postgres database (PostgresDetails), not WaveMaker's WMPostgresSQLDialect.
 */
public final class GuidCapableDialects {

    private GuidCapableDialects() {
    }

    public static class Hsql extends WMHSQLDialect {
        @Override
        public String getSelectGUIDString() {
            return "call uuid()";
        }
    }

    public static class Postgres extends PostgreSQLDialect {
        @Override
        public String getSelectGUIDString() {
            return "select gen_random_uuid()";
        }
    }
}
