/*******************************************************************************
 * Copyright (C) 2025-2026 WaveMaker, Inc. All Rights Reserved.
 *
 * This software is the confidential and proprietary information of WaveMaker, Inc.
 * You shall not disclose such Confidential Information and shall use it only in accordance with the
 * terms of the source code license agreement you entered into with WaveMaker, Inc.
 ******************************************************************************/
package com.wavemaker.runtime.data.replacers;

import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.Map;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.wavemaker.runtime.commons.variable.Scope;
import com.wavemaker.runtime.data.support.ServerVariables;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Reproduces what the entity interceptor does on INSERT and UPDATE ({@code WMEntityInterceptor.onPersist} and
 * {@code onFlushDirty} call {@link EntityValueReplacer#apply}) for columns whose Java type differs from the value the
 * SERVER variable supplies. Without type conversion the reflective setter fails with
 * {@code IllegalArgumentException: argument type mismatch}, which is a 500 for the end user.
 */
class ServerValueTypeMismatchTest {

    private static final Timestamp NOW = Timestamp.valueOf("2026-01-02 03:04:05");

    @BeforeEach
    void stubServerVariables() {
        // user_id comes as a String, as SecurityService.getUserId() does
        Map<String, Object> values = Map.of(
            "user_id", "5",
            "timestamp", NOW,
            "date_time", LocalDateTime.of(2026, 1, 2, 3, 4, 5));
        ServerVariables.use(name -> values.get(name));
    }

    @AfterEach
    void resetServerVariables() {
        ServerVariables.reset();
    }

    @Test
    void insertSetsIntegerColumnFromUserIdAndLocalDateTimeColumnFromTimestamp() {
        EntityValueReplacer replacer = new EntityValueReplacerBuilder().build(AuditedTypedEntity.class);
        AuditedTypedEntity entity = new AuditedTypedEntity();

        replacer.apply(new ListenerContext(entity, Scope.INSERT));

        assertEquals(5, entity.getCreatedBy());
        assertEquals(LocalDateTime.of(2026, 1, 2, 3, 4, 5), entity.getCreatedAt());
    }

    @Test
    void updateSetsTimestampColumnFromDateTime() {
        EntityValueReplacer replacer = new EntityValueReplacerBuilder().build(AuditedTypedEntity.class);
        AuditedTypedEntity entity = new AuditedTypedEntity();

        replacer.apply(new ListenerContext(entity, Scope.UPDATE));

        assertEquals(NOW, entity.getModifiedAt());
    }
}
