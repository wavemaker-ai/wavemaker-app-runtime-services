/*******************************************************************************
 * Copyright (C) 2025-2026 WaveMaker, Inc. All Rights Reserved.
 *
 * This software is the confidential and proprietary information of WaveMaker, Inc.
 * You shall not disclose such Confidential Information and shall use it only in accordance with the
 * terms of the source code license agreement you entered into with WaveMaker, Inc.
 ******************************************************************************/
package com.wavemaker.runtime.data.support.entity;

import java.io.Serializable;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.SequenceGenerator;
import jakarta.persistence.Table;

/**
 * Shaped like an entity Studio generates for a table whose id comes from a database sequence
 * (wavemaker-studio-app-db-impl, templates/data/pojo/generatorAnnotations.ftl, type SEQUENCE): a named, back-quoted
 * sequence with allocationSize 1, so one sequence call per insert.
 */
@Entity
@Table(name = "`HRDB_PROJECT`")
public class HrdbProject implements Serializable {

    private Integer projectId;
    private String name;

    @Id
    @SequenceGenerator(name = "generator", sequenceName = "`HRDB_PROJECT_SEQ`", allocationSize = 1)
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "generator")
    @Column(name = "`PROJECT_ID`", nullable = false, scale = 0, precision = 10)
    public Integer getProjectId() {
        return projectId;
    }

    public void setProjectId(Integer projectId) {
        this.projectId = projectId;
    }

    @Column(name = "`NAME`", nullable = false, length = 255)
    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }
}
