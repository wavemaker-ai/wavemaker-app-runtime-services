/*******************************************************************************
 * Copyright (C) 2025-2026 WaveMaker, Inc. All Rights Reserved.
 *
 * This software is the confidential and proprietary information of WaveMaker, Inc.
 * You shall not disclose such Confidential Information and shall use it only in accordance with the
 * terms of the source code license agreement you entered into with WaveMaker, Inc.
 ******************************************************************************/
package com.wavemaker.runtime.data.support;

import java.util.ArrayList;
import java.util.List;

import org.hibernate.resource.jdbc.spi.StatementInspector;

/**
 * Records every SQL statement Hibernate prepares, unchanged, so a test can check what reached the database. A
 * {@link StatementInspector} rather than {@code Interceptor.onPrepareStatement}: it does not take the SessionFactory's
 * single Interceptor slot (WMEntityInterceptor's, in an app), and it still exists in Hibernate 6 and 7, where
 * onPrepareStatement was removed.
 */
public class SqlRecorder implements StatementInspector {

    private final List<String> statements = new ArrayList<>();

    @Override
    public synchronized String inspect(String sql) {
        statements.add(sql);
        return sql;
    }

    public synchronized void clear() {
        statements.clear();
    }

    public synchronized List<String> statements() {
        return List.copyOf(statements);
    }
}
