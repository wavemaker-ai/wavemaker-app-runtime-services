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

/**
 * The id class Studio generates for a composite primary key (templates/data/pojo.ftl): plain fields, no mapping.
 */
public class HrdbEmployeeSkillId implements Serializable {

    private Integer empId;
    private String skill;

    public Integer getEmpId() {
        return this.empId;
    }

    public void setEmpId(Integer empId) {
        this.empId = empId;
    }

    public String getSkill() {
        return this.skill;
    }

    public void setSkill(String skill) {
        this.skill = skill;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof HrdbEmployeeSkillId)) return false;
        final HrdbEmployeeSkillId that = (HrdbEmployeeSkillId) o;
        return Objects.equals(getEmpId(), that.getEmpId()) && Objects.equals(getSkill(), that.getSkill());
    }

    @Override
    public int hashCode() {
        return Objects.hash(getEmpId(), getSkill());
    }
}
