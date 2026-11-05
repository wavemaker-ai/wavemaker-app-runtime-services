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
 * The child of {@link HrdbCascadeDepartment}, mapped as Studio generates it: the same shape as {@link HrdbEmployee},
 * which enabling cascade does not change - the DEPT_ID column written through a plain property, plus a lazy, read-only
 * many-to-one whose setter copies the department's id into it.
 */
@Entity
@Table(name = "`HRDB_CASCADE_EMPLOYEE`")
public class HrdbCascadeEmployee implements Serializable {

    private Integer empId;
    private String firstName;
    private Integer deptId;
    private HrdbCascadeDepartment department;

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

    @Column(name = "`DEPT_ID`", nullable = true, scale = 0, precision = 10)
    public Integer getDeptId() {
        return deptId;
    }

    public void setDeptId(Integer deptId) {
        this.deptId = deptId;
    }

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "`DEPT_ID`", referencedColumnName = "`DEPT_ID`", insertable = false, updatable = false,
        foreignKey = @ForeignKey(name = "`HRDB_CASCADE_EMP_DEPT_FK`"))
    public HrdbCascadeDepartment getDepartment() {
        return department;
    }

    public void setDepartment(HrdbCascadeDepartment department) {
        if (department != null) {
            this.deptId = department.getDeptId();
        }
        this.department = department;
    }
}
