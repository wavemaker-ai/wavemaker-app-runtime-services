/*******************************************************************************
 * Copyright (C) 2025-2026 WaveMaker, Inc. All Rights Reserved.
 *
 * This software is the confidential and proprietary information of WaveMaker, Inc.
 * You shall not disclose such Confidential Information and shall use it only in accordance with the
 * terms of the source code license agreement you entered into with WaveMaker, Inc.
 ******************************************************************************/
package com.wavemaker.runtime.data.dao.callbacks;

import java.sql.Statement;
import java.util.List;
import java.util.Map;

import org.hibernate.Session;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import com.wavemaker.runtime.commons.variable.VariableType;
import com.wavemaker.runtime.data.dao.procedure.parameters.ResolvableParam;
import com.wavemaker.runtime.data.dao.procedure.parameters.RuntimeParameter;
import com.wavemaker.runtime.data.model.CustomProcedure;
import com.wavemaker.runtime.data.model.CustomProcedureParam;
import com.wavemaker.runtime.data.model.JavaType;
import com.wavemaker.runtime.data.model.procedures.ProcedureParameter;
import com.wavemaker.runtime.data.model.procedures.ProcedureParameterType;
import com.wavemaker.runtime.data.support.AbstractHibernateIntegrationTest;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Covers scenario "proc-legacy-executor" from the runtime-db use-case specification:
 * {@link LegacyNativeProcedureExecutor} is the older JDBC-only procedure execution path (predates
 * {@link NativeProcedureExecutor}, which is covered directly in {@code NativeProcedureExecutorIntegrationTest}).
 * Its OUT-parameter result shape is structurally equivalent - a singleton list wrapping a
 * {@code Map<paramName, value>} - for the non-cursor, non-result-set case.
 *
 * <p>{@code executeNativeJDBCCall} once opened the session's connection in a try-with-resources and so closed the
 * connection of the caller's transaction, breaking everything after the call in it. It now runs through
 * {@code session.doReturningWork}, which leaves the connection open:
 * {@link #executingThroughTheSessionOfTheCurrentTransactionLeavesTheTransactionUsable} guards that.
 */
class LegacyNativeProcedureExecutorIntegrationTest extends AbstractHibernateIntegrationTest {

    @BeforeAll
    static void createStoredProcedure() {
        hibernateTemplate.execute(session -> {
            session.doWork((java.sql.Connection connection) -> {
                try (Statement statement = connection.createStatement()) {
                    switch (testDb()) {
                        // Postgres PROCEDUREs cannot declare a plain OUT parameter at all - a FUNCTION is the
                        // real Postgres equivalent here (see WMProcedureExecutorImplIntegrationTest).
                        case POSTGRES -> statement.execute(
                            "CREATE FUNCTION double_value_legacy(IN x INTEGER, OUT y INTEGER) "
                                + "LANGUAGE plpgsql AS $$ BEGIN y := x * 2; END; $$");
                        case MYSQL -> statement.execute(
                            "CREATE PROCEDURE double_value_legacy(IN x INTEGER, OUT y INTEGER) "
                                + "BEGIN SET y = x * 2; END");
                        default -> statement.execute(
                            "CREATE PROCEDURE double_value_legacy(IN x INTEGER, OUT y INTEGER) "
                                + "MODIFIES SQL DATA "
                                + "BEGIN ATOMIC "
                                + "SET y = x * 2; "
                                + "END");
                    }
                }
            });
            return null;
        });
    }

    @Test
    void executesAProcedureViaTheLegacyJdbcPathAndReturnsAStructurallyEquivalentResult() {
        CustomProcedureParam inParam = new CustomProcedureParam(
            "x", 21, ProcedureParameterType.IN, Integer.class.getName());
        CustomProcedureParam outParam = new CustomProcedureParam(
            "y", null, ProcedureParameterType.OUT, Integer.class.getName());

        CustomProcedure procedure = new CustomProcedure("{call double_value_legacy(?, ?)}",
            List.of(inParam, outParam));

        // An independent session, as a caller outside any transaction would use.
        List<Object> result;
        try (Session independentSession = sessionFactory.openSession()) {
            result = LegacyNativeProcedureExecutor.executeProcedure(independentSession, procedure);
        }

        assertEquals(List.of(Map.of("y", 42)), result);
        // The spec: the legacy result is structurally identical to the standard path's for the same call.
        assertEquals(nativeResultOfTheSameCall(), result);
    }

    @Test
    void executingThroughTheSessionOfTheCurrentTransactionLeavesTheTransactionUsable() {
        // The call runs on the connection of the caller's transaction, which has to stay open for whatever follows
        // in that transaction and for its commit or rollback (see class javadoc).
        CustomProcedure procedure = new CustomProcedure("{call double_value_legacy(?, ?)}", List.of(
            new CustomProcedureParam("x", 21, ProcedureParameterType.IN, Integer.class.getName()),
            new CustomProcedureParam("y", null, ProcedureParameterType.OUT, Integer.class.getName())));

        List<Object> result = LegacyNativeProcedureExecutor.executeProcedure(currentSession(), procedure);

        assertEquals(List.of(Map.of("y", 42)), result);
        assertEquals(0L, currentSession().createQuery("select count(e) from Employee e", Long.class).uniqueResult());
    }

    private static List<Object> nativeResultOfTheSameCall() {
        List<ResolvableParam> params = List.of(
            new RuntimeParameter(integerParam("x", ProcedureParameterType.IN), Map.of("x", 21)),
            new RuntimeParameter(integerParam("y", ProcedureParameterType.OUT), Map.of()));
        return NativeProcedureExecutor.convertToOldResponse(
            NativeProcedureExecutor.execute(currentSession(), "{call double_value_legacy(?, ?)}", params, Map.class));
    }

    private static ProcedureParameter integerParam(String name, ProcedureParameterType parameterType) {
        ProcedureParameter parameter = new ProcedureParameter();
        parameter.setName(name);
        parameter.setType(JavaType.INTEGER);
        parameter.setParameterType(parameterType);
        parameter.setVariableType(VariableType.PROMPT);
        return parameter;
    }
}
