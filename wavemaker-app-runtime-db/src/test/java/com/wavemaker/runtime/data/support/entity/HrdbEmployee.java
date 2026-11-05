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
import jakarta.persistence.FetchType;
import jakarta.persistence.ForeignKey;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

/**
 * Shaped like the Employee entity Studio generates for hrdb, with cascade left off (the default)
 * (wavemaker-studio-app-db-impl, templates/data/pojo/template.ftl and relationAnnotations.ftl): the DEPT_ID foreign
 * key is mapped twice - as a plain column, which is what gets written, and as a lazy, read-only many-to-one whose
 * setter copies the department's id into that column. Without cascade, Studio gives {@link HrdbDepartment} no
 * collection of employees.
 */
@Entity
@Table(name = "`HRDB_EMPLOYEE`")
public class HrdbEmployee implements Serializable {

    private Integer empId;
    private String firstName;
    private String lastName;
    private Integer deptId;
    private HrdbDepartment department;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "`EMP_ID`", nullable = false, scale = 0, precision = 10)
    public Integer getEmpId() {
        return empId;
    }

    public void setEmpId(Integer empId) {
        this.empId = empId;
    }

    @Column(name = "`FIRST_NAME`", nullable = true, length = 255)
    public String getFirstName() {
        return firstName;
    }

    public void setFirstName(String firstName) {
        this.firstName = firstName;
    }

    @Column(name = "`LAST_NAME`", nullable = true, length = 255)
    public String getLastName() {
        return lastName;
    }

    public void setLastName(String lastName) {
        this.lastName = lastName;
    }

    @Column(name = "`DEPT_ID`", nullable = true, scale = 0, precision = 10)
    public Integer getDeptId() {
        return deptId;
    }

    public void setDeptId(Integer deptId) {
        this.deptId = deptId;
    }

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "`DEPT_ID`", referencedColumnName = "`DEPT_ID`", insertable = false, updatable = false,
        foreignKey = @ForeignKey(name = "`HRDB_EMP_DEPT_FK`"))
    public HrdbDepartment getDepartment() {
        return department;
    }

    public void setDepartment(HrdbDepartment department) {
        if (department != null) {
            this.deptId = department.getDeptId();
        }
        this.department = department;
    }
}
