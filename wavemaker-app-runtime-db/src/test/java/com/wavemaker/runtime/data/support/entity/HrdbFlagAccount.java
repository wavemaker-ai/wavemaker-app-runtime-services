/*******************************************************************************
 * Copyright (C) 2025-2026 WaveMaker, Inc. All Rights Reserved.
 *
 * This software is the confidential and proprietary information of WaveMaker, Inc.
 * You shall not disclose such Confidential Information and shall use it only in accordance with the
 * terms of the source code license agreement you entered into with WaveMaker, Inc.
 ******************************************************************************/
package com.wavemaker.runtime.data.support.entity;

import java.io.Serializable;

import org.hibernate.type.TrueFalseConverter;
import org.hibernate.type.YesNoConverter;

import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * Shaped like an entity Studio generates (templates/data/pojo/template.ftl and columnAnnotations.ftl) for a table whose
 * YES_OR_NO and TRUE_OR_FALSE columns are CHAR(1) holding 'Y'/'N' and 'T'/'F', as a real database has them: the JPA
 * mapping on the getters, and the {@code @Convert} on the getter after {@code @Column}, where Studio emits it since
 * WMS-32219 (under property access Hibernate ignores a {@code @Convert} on the field).
 *
 * <p>The one addition to the generated shape is {@code columnDefinition = "char(1)"}, so hbm2ddl builds the CHAR(1)
 * column the real table has. Without it hbm2ddl derives the column from the Boolean (a boolean or bit(1) column), and a
 * test could not tell whether the converter ran.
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
    @Convert(converter = YesNoConverter.class)
    public Boolean getActive() {
        return this.active;
    }

    public void setActive(Boolean active) {
        this.active = active;
    }

    @Column(name = "`VERIFIED`", nullable = true, length = 1, columnDefinition = "char(1)")
    @Convert(converter = TrueFalseConverter.class)
    public Boolean getVerified() {
        return this.verified;
    }

    public void setVerified(Boolean verified) {
        this.verified = verified;
    }
}
