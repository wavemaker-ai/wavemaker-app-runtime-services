/*******************************************************************************
 * Copyright (C) 2025-2026 WaveMaker, Inc. All Rights Reserved.
 *
 * This software is the confidential and proprietary information of WaveMaker, Inc.
 * You shall not disclose such Confidential Information and shall use it only in accordance with the
 * terms of the source code license agreement you entered into with WaveMaker, Inc.
 ******************************************************************************/
package com.wavemaker.runtime.data.exception.resolver;

import jakarta.servlet.http.HttpServletResponse;

import org.junit.jupiter.api.Test;

import com.wavemaker.commons.MessageResource;
import com.wavemaker.runtime.data.exception.InvalidQueryException;
import com.wavemaker.runtime.exception.resolver.ErrorResolution;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

class DbExceptionResolverTest {

    @Test
    void anInvalidQueryExceptionIsABadRequestCarryingItsMessage() {
        InvalidQueryException exception = new InvalidQueryException("At 1:20 and token 'where'",
            new IllegalArgumentException());

        ErrorResolution resolution = new DbExceptionResolver().tryResolve(exception).orElseThrow();

        assertEquals(HttpServletResponse.SC_BAD_REQUEST, resolution.getStatus());
        assertSame(MessageResource.INVALID_INPUT, resolution.getMessageResource());
        assertArrayEquals(new Object[]{"At 1:20 and token 'where'"}, resolution.getArgs());
    }
}
