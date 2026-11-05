/*******************************************************************************
 * Copyright (C) 2025-2026 WaveMaker, Inc. All Rights Reserved.
 *
 * This software is the confidential and proprietary information of WaveMaker, Inc.
 * You shall not disclose such Confidential Information and shall use it only in accordance with the
 * terms of the source code license agreement you entered into with WaveMaker, Inc.
 ******************************************************************************/
package com.wavemaker.runtime.data.support.entity;

import java.io.Serializable;
import java.util.List;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.PostPersist;
import jakarta.persistence.Table;

/**
 * Shaped like the Department entity Studio generates for hrdb when cascade is enabled and the relation's cascade
 * remove option is REMOVE (wavemaker-studio-app-db-impl, templates/data/pojo/template.ftl and relationAnnotations.ftl):
 * a lazy one-to-many of its employees, cascading PERSIST and MERGE plus REMOVE, and a @PostPersist that points each
 * employee in the list back at the new department. {@link HrdbCascadeEmployee} is its child.
 */
@Entity
@Table(name = "`HRDB_CASCADE_DEPARTMENT`")
public class HrdbCascadeDepartment implements Serializable {

    private Integer deptId;
    private String name;
    private List<HrdbCascadeEmployee> employees;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "`DEPT_ID`", nullable = false, scale = 0, precision = 10)
    public Integer getDeptId() {
        return deptId;
    }

    public void setDeptId(Integer deptId) {
        this.deptId = deptId;
    }

    @Column(name = "`NAME`", nullable = false, length = 255)
    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    @OneToMany(fetch = FetchType.LAZY, mappedBy = "department",
        cascade = {CascadeType.PERSIST, CascadeType.MERGE, CascadeType.REMOVE})
    public List<HrdbCascadeEmployee> getEmployees() {
        return employees;
    }

    public void setEmployees(List<HrdbCascadeEmployee> employees) {
        this.employees = employees;
    }

    @PostPersist
    public void onPostPersist() {
        if (employees != null) {
            employees.forEach(_employee -> _employee.setDepartment(this));
        }
    }
}
