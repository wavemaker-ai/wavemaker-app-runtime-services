/*******************************************************************************
 * Copyright (C) 2025-2026 WaveMaker, Inc. All Rights Reserved.
 *
 * This software is the confidential and proprietary information of WaveMaker, Inc.
 * You shall not disclose such Confidential Information and shall use it only in accordance with the
 * terms of the source code license agreement you entered into with WaveMaker, Inc.
 ******************************************************************************/
package com.wavemaker.runtime.data.support;

import com.wavemaker.runtime.data.dao.WMGenericDaoImpl;
import com.wavemaker.runtime.data.dao.WMSessionTemplate;
import com.wavemaker.runtime.data.dao.query.types.wmql.WMQLDefaultTypeHelper;
import com.wavemaker.runtime.data.support.entity.HrdbEmployeeSkill;
import com.wavemaker.runtime.data.support.entity.HrdbEmployeeSkillId;

public class TestHrdbEmployeeSkillDao extends WMGenericDaoImpl<HrdbEmployeeSkill, HrdbEmployeeSkillId> {

    public TestHrdbEmployeeSkillDao(final WMSessionTemplate template) {
        super(HrdbEmployeeSkill.class, template, new WMQLDefaultTypeHelper());
        init();
    }
}
