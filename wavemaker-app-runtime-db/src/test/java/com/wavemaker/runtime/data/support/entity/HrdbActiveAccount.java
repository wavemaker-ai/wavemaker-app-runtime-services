/*******************************************************************************
 * Copyright (C) 2025-2026 WaveMaker, Inc. All Rights Reserved.
 *
 * This software is the confidential and proprietary information of WaveMaker, Inc.
 * You shall not disclose such Confidential Information and shall use it only in accordance with the
 * terms of the source code license agreement you entered into with WaveMaker, Inc.
 ******************************************************************************/
package com.wavemaker.runtime.data.support.entity;

import java.io.Serializable;

import org.hibernate.annotations.SQLRestriction;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * Shaped like an entity Studio generates for a table with a filter (templates/data/pojo/template.ftl): the filter text
 * becomes {@code @SQLRestriction}, here naming its column back-quoted like the rest of the generated mapping.
 */
@Entity
@Table(name = "`HRDB_ACTIVE_ACCOUNT`")
@SQLRestriction("`ACTIVE` = 1")
public class HrdbActiveAccount implements Serializable {

    private Integer accountId;
    private String name;
    private Integer active;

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

    @Column(name = "`ACTIVE`", nullable = true, scale = 0, precision = 10)
    public Integer getActive() {
        return this.active;
    }

    public void setActive(Integer active) {
        this.active = active;
    }
}
