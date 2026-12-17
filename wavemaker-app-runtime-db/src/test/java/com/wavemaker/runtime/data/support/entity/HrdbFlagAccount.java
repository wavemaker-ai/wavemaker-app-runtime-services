/*******************************************************************************
 * Copyright (C) 2025-2026 WaveMaker, Inc. All Rights Reserved.
 *
 * This software is the confidential and proprietary information of WaveMaker, Inc.
 * You shall not disclose such Confidential Information and shall use it only in accordance with the
 * terms of the source code license agreement you entered into with WaveMaker, Inc.
 ******************************************************************************/
package com.wavemaker.runtime.data.support.entity;

import java.io.Serializable;

import org.hibernate.annotations.JdbcType;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import com.wavemaker.runtime.data.types.WMTrueFalseJdbcType;
import com.wavemaker.runtime.data.types.WMYesNoJdbcType;

/**
 * Shaped like a generated data service entity for a table whose YES_OR_NO and TRUE_OR_FALSE columns are CHAR(1), as a
 * real database has them: the JPA mapping on the getters, and the {@code @JdbcType} on the getter after {@code @Column}
 * (under property access Hibernate ignores a {@code @JdbcType} on the field).
 *
 * <p>The one addition to the generated shape is {@code columnDefinition = "char(1)"}, so hbm2ddl builds the CHAR(1)
 * column the real table has, whatever column type the mapping derives.
 */
@Entity
@Table(name = "`HRDB_FLAG_ACCOUNT`")
public class HrdbFlagAccount implements Serializable {

    private Boolean active;
    private Boolean verified;
    private Integer accountId;

    @Id
    @Column(name = "`ACCOUNT_ID`", nullable = false, scale = 0, precision = 10)
    public Integer getAccountId() {
        return this.accountId;
    }

    public void setAccountId(Integer accountId) {
        this.accountId = accountId;
    }

    @Column(name = "`ACTIVE`", nullable = true, length = 1, columnDefinition = "char(1)")
    @JdbcType(WMYesNoJdbcType.class)
    public Boolean getActive() {
        return this.active;
    }

    public void setActive(Boolean active) {
        this.active = active;
    }

    @Column(name = "`VERIFIED`", nullable = true, length = 1, columnDefinition = "char(1)")
    @JdbcType(WMTrueFalseJdbcType.class)
    public Boolean getVerified() {
        return this.verified;
    }

    public void setVerified(Boolean verified) {
        this.verified = verified;
    }
}
