/*******************************************************************************
 * Copyright (C) 2025-2026 WaveMaker, Inc. All Rights Reserved.
 *
 * This software is the confidential and proprietary information of WaveMaker, Inc.
 * You shall not disclose such Confidential Information and shall use it only in accordance with the
 * terms of the source code license agreement you entered into with WaveMaker, Inc.
 ******************************************************************************/
package com.wavemaker.runtime.data.support.entity;

import java.util.ArrayList;
import java.util.List;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.Table;

/**
 * The parent of a Studio relation with cascade enabled and cascade remove NONE or DETACH, which both give the relation
 * the cascade types PERSIST and MERGE only (RelationProperty.getCascadeOptions); REMOVE adds CascadeType.REMOVE, which
 * HrdbCascadeDepartment has. Its employees have tasks, to cover a grandchild level.
 */
@Entity
@Table(name = "CASCADE_DEPT")
public class CascadeDept {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    public Integer id;

    public String name;

    @OneToMany(fetch = FetchType.LAZY, mappedBy = "dept", cascade = {CascadeType.PERSIST, CascadeType.MERGE})
    public List<CascadeEmp> emps = new ArrayList<>();
}
