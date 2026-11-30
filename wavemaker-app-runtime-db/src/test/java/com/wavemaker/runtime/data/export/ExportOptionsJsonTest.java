/*******************************************************************************
 * Copyright (C) 2026 WaveMaker, Inc. All Rights Reserved.
 *
 * This software is the confidential and proprietary information of WaveMaker, Inc.
 * You shall not disclose such Confidential Information and shall use it only in accordance with the
 * terms of the source code license agreement you entered into with WaveMaker, Inc.
 ******************************************************************************/
package com.wavemaker.runtime.data.export;

import org.junit.jupiter.api.Test;

import com.wavemaker.runtime.commons.WMObjectMapper;

import static org.junit.jupiter.api.Assertions.assertEquals;

public class ExportOptionsJsonTest {

    @Test
    public void readsFieldsGivenAsTextOrObject() {
        ExportOptions options = WMObjectMapper.getInstance().readValue("{\"fields\":[\"name\",{\"field\":\"id\",\"header\":\"Id\"}]}",
            ExportOptions.class);

        assertEquals("name", options.getFields().get(0).getField());
        assertEquals("id", options.getFields().get(1).getField());
        assertEquals("Id", options.getFields().get(1).getHeader());
    }
}
