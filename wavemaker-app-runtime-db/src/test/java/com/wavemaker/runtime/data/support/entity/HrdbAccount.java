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
import jakarta.persistence.Version;

/**
 * Shaped like an entity Studio generates (wavemaker-studio-app-db-impl, templates/data/pojo/template.ftl and
 * columnAnnotations.ftl) for a table with an ASSIGNED id, Y/N and T/F boolean columns and a version column. As
 * generated: the JPA mapping is on the getters, but the {@code @Convert} of a YES_OR_NO or TRUE_OR_FALSE column is on
 * the field, and the id has no {@code @GeneratedValue}. {@link HrdbActiveAccount} covers a table filter.
 */
@Entity
@Table(name = "`HRDB_ACCOUNT`")
public class HrdbAccount implements Serializable {

    @Convert(converter = YesNoConverter.class)
    private Boolean active;
    @Convert(converter = TrueFalseConverter.class)
    private Boolean verified;
    private Integer accountId;
    private String name;
    private Integer version;

    @Id
    @Column(name = "`ACCOUNT_ID`", nullable = false, scale = 0, precision = 10)
    public Integer getAccountId() {
        return this.accountId;
    }

    public void setAccountId(Integer accountId) {
        this.accountId = accountId;
    }

    @Column(name = "`NAME`", nullable = false, length = 255)
    public String getName() {
        return this.name;
    }

    public void setName(String name) {
        this.name = name;
    }

    @Column(name = "`ACTIVE`", nullable = true, length = 1)
    public Boolean getActive() {
        return this.active;
    }

    public void setActive(Boolean active) {
        this.active = active;
    }

    @Column(name = "`VERIFIED`", nullable = true, length = 1)
    public Boolean getVerified() {
        return this.verified;
    }

    public void setVerified(Boolean verified) {
        this.verified = verified;
    }

    @Column(name = "`VERSION`", nullable = true, scale = 0, precision = 10)
    @Version
    public Integer getVersion() {
        return this.version;
    }

    public void setVersion(Integer version) {
        this.version = version;
    }
}
