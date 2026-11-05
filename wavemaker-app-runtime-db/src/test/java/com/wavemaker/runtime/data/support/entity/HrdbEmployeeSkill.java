/*******************************************************************************
 * Copyright (C) 2025-2026 WaveMaker, Inc. All Rights Reserved.
 *
 * This software is the confidential and proprietary information of WaveMaker, Inc.
 * You shall not disclose such Confidential Information and shall use it only in accordance with the
 * terms of the source code license agreement you entered into with WaveMaker, Inc.
 ******************************************************************************/
package com.wavemaker.runtime.data.support.entity;

import java.io.Serializable;
import java.util.Objects;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;

/**
 * Shaped like the entity Studio generates for a table with a composite primary key (templates/data/pojo/template.ftl,
 * tableAnnotations.ftl): {@code @IdClass} on the class, {@code @Id} and {@code @Column} on each key getter, no
 * generator. {@link EmployeeProject} covers a composite key mapped on the fields instead.
 */
@Entity
@Table(name = "`HRDB_EMPLOYEE_SKILL`")
@IdClass(HrdbEmployeeSkillId.class)
public class HrdbEmployeeSkill implements Serializable {

    private Integer empId;
    private String skill;
    private Integer level;

    @Id
    @Column(name = "`EMP_ID`", nullable = false, scale = 0, precision = 10)
    public Integer getEmpId() {
        return this.empId;
    }

    public void setEmpId(Integer empId) {
        this.empId = empId;
    }

    @Id
    @Column(name = "`SKILL`", nullable = false, length = 50)
    public String getSkill() {
        return this.skill;
    }

    public void setSkill(String skill) {
        this.skill = skill;
    }

    @Column(name = "`SKILL_LEVEL`", nullable = true, scale = 0, precision = 10)
    public Integer getLevel() {
        return this.level;
    }

    public void setLevel(Integer level) {
        this.level = level;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof HrdbEmployeeSkill)) return false;
        final HrdbEmployeeSkill that = (HrdbEmployeeSkill) o;
        return Objects.equals(getEmpId(), that.getEmpId()) && Objects.equals(getSkill(), that.getSkill());
    }

    @Override
    public int hashCode() {
        return Objects.hash(getEmpId(), getSkill());
    }
}
