/*******************************************************************************
 * Copyright (C) 2025-2026 WaveMaker, Inc. All Rights Reserved.
 *
 * This software is the confidential and proprietary information of WaveMaker, Inc.
 * You shall not disclose such Confidential Information and shall use it only in accordance with the
 * terms of the source code license agreement you entered into with WaveMaker, Inc.
 ******************************************************************************/
package com.wavemaker.runtime.data.dao.procedure.parameters;

import java.util.Map;

import org.junit.jupiter.api.Test;

import com.wavemaker.runtime.commons.variable.VariableType;
import com.wavemaker.runtime.data.model.JavaType;
import com.wavemaker.runtime.data.model.procedures.ProcedureParameter;
import com.wavemaker.runtime.data.model.procedures.ProcedureParameterType;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

/**
 * {@link RuntimeParameter} resolves its value from the request-time params map for a plain ({@link
 * VariableType#PROMPT}) parameter, or from a {@code VariableValueProvider} (SERVER/APP_ENVIRONMENT variables) for
 * a variable-backed one. The variable-backed path needs a live Spring {@code WMAppContext} (looks up the
 * provider bean via {@code WMAppContext.getInstance()}), which nothing in this harness sets up, so it is out of
 * scope for this pass - only the {@code PROMPT} path is covered.
 */
class RuntimeParameterTest {

    private static ProcedureParameter parameter(JavaType type, VariableType variableType, String variableName) {
        ProcedureParameter parameter = new ProcedureParameter();
        parameter.setName("x");
        parameter.setType(type);
        parameter.setParameterType(ProcedureParameterType.IN);
        parameter.setVariableType(variableType);
        parameter.setVariableName(variableName);
        return parameter;
    }

    @Test
    void getValueResolvesFromParamsMapForAPromptParameter() {
        ProcedureParameter parameter = new ProcedureParameter();
        parameter.setName("x");
        parameter.setType(JavaType.INTEGER);
        parameter.setParameterType(ProcedureParameterType.IN);
        parameter.setVariableType(VariableType.PROMPT);

        RuntimeParameter runtimeParameter = new RuntimeParameter(parameter, Map.of("x", 21));

        assertEquals(21, runtimeParameter.getValue());
        assertSame(parameter, runtimeParameter.getParameter());
    }

    @Test
    void getValueIsNullWhenParamsMapHasNoEntryForTheParameter() {
        ProcedureParameter parameter = new ProcedureParameter();
        parameter.setName("x");
        parameter.setType(JavaType.INTEGER);
        parameter.setParameterType(ProcedureParameterType.IN);
        parameter.setVariableType(VariableType.PROMPT);

        RuntimeParameter runtimeParameter = new RuntimeParameter(parameter, Map.of());

        assertNull(runtimeParameter.getValue());
    }

    // A value of another kind of date than the type of the parameter is converted, as in 12.1.1: the generated service
    // passes whatever kind Spring bound from the request text, for example a Timestamp for text with a time part.

    @Test
    void aDateParameterGivenATimestampKeepsTheDay() {
        Object value = new RuntimeParameter(parameter(JavaType.DATE, VariableType.PROMPT, null),
            Map.of("x", java.sql.Timestamp.valueOf("2024-01-15 10:30:00"))).getValue();

        assertEquals("2024-01-15", value.toString());
    }

    @Test
    void aTimeParameterGivenATimestampKeepsTheTimeOfDay() {
        Object value = new RuntimeParameter(parameter(JavaType.TIME, VariableType.PROMPT, null),
            Map.of("x", java.sql.Timestamp.valueOf("2024-01-15 10:30:00"))).getValue();

        assertEquals("10:30:00", value.toString());
    }

    @Test
    void aTimestampParameterGivenAPlainUtilDateBecomesATimestamp() {
        Object value = new RuntimeParameter(parameter(JavaType.TIMESTAMP, VariableType.PROMPT, null),
            Map.of("x", new java.util.Date(1700000000123L))).getValue();

        assertEquals(new java.sql.Timestamp(1700000000123L), value);
    }
}
