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

import com.wavemaker.runtime.commons.annotations.WMValueInject;
import com.wavemaker.runtime.commons.variable.Scope;
import com.wavemaker.runtime.commons.variable.VariableType;

/**
 * Fixture whose columns are NOT of the type the server supplies: USER_ID is a String, TIMESTAMP is a
 * {@link Timestamp} and DATE_TIME is a {@link LocalDateTime}.
 */
public class AuditedTypedEntity {

    @WMValueInject(type = VariableType.SERVER, name = "user_id", scopes = {Scope.INSERT})
    private Integer createdBy;

    @WMValueInject(type = VariableType.SERVER, name = "timestamp", scopes = {Scope.INSERT})
    private LocalDateTime createdAt;

    @WMValueInject(type = VariableType.SERVER, name = "date_time", scopes = {Scope.UPDATE})
    private Timestamp modifiedAt;

    public Integer getCreatedBy() {
        return createdBy;
    }

    public void setCreatedBy(Integer createdBy) {
        this.createdBy = createdBy;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(LocalDateTime createdAt) {
        this.createdAt = createdAt;
    }

    public Timestamp getModifiedAt() {
        return modifiedAt;
    }

    public void setModifiedAt(Timestamp modifiedAt) {
        this.modifiedAt = modifiedAt;
    }
}
