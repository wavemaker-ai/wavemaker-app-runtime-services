/*******************************************************************************
 * Copyright (C) 2025-2026 WaveMaker, Inc. All Rights Reserved.
 *
 * This software is the confidential and proprietary information of WaveMaker, Inc.
 * You shall not disclose such Confidential Information and shall use it only in accordance with the
 * terms of the source code license agreement you entered into with WaveMaker, Inc.
 ******************************************************************************/
package com.wavemaker.runtime.data.dao.callbacks;

import java.lang.reflect.Method;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;
import java.util.Map;

import org.hibernate.engine.jdbc.connections.spi.ConnectionProvider;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.data.domain.PageRequest;

import com.wavemaker.runtime.commons.variable.VariableType;
import com.wavemaker.runtime.data.dao.procedure.parameters.ResolvableParam;
import com.wavemaker.runtime.data.dao.procedure.parameters.RuntimeParameter;
import com.wavemaker.runtime.data.dao.query.WMQueryExecutorImpl;
import com.wavemaker.runtime.data.model.JavaType;
import com.wavemaker.runtime.data.model.procedures.ProcedureParameter;
import com.wavemaker.runtime.data.model.procedures.ProcedureParameterType;
import com.wavemaker.runtime.data.model.queries.QueryType;
import com.wavemaker.runtime.data.model.queries.RuntimeQuery;
import com.wavemaker.runtime.data.support.AbstractHibernateIntegrationTest;
import com.wavemaker.runtime.data.support.entity.Employee;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * MySQL stored FUNCTIONs, which return a value instead of setting OUT parameters, run only with
 * {@code -Dwm.test.db=mysql}: called through {@link NativeProcedureExecutor} in the JDBC escape a function takes,
 * {@code {? = call f(?)}} (the return value is the first, OUT, parameter), and from a native query. Every test states
 * the correct behaviour, so a failing test is a bug to fix.
 */
@EnabledIfSystemProperty(named = "wm.test.db", matches = "mysql")
class MySqlStoredFunctionIntegrationTest extends AbstractHibernateIntegrationTest {

    @BeforeAll
    static void createFunctions() {
        // DETERMINISTIC / READS SQL DATA: MySQL refuses a function without one while binary logging is on.
        asAnotherClient("CREATE FUNCTION add_tax(amount DECIMAL(10,2)) RETURNS DECIMAL(10,2) DETERMINISTIC "
            + "RETURN amount * 1.10");
        asAnotherClient("CREATE FUNCTION count_active_employees() RETURNS INT READS SQL DATA "
            + "RETURN (SELECT COUNT(*) FROM Employee WHERE active = TRUE)");
    }

    private static ProcedureParameter param(String name, ProcedureParameterType parameterType, JavaType type) {
        ProcedureParameter parameter = new ProcedureParameter();
        parameter.setName(name);
        parameter.setType(type);
        parameter.setParameterType(parameterType);
        parameter.setVariableType(VariableType.PROMPT);
        return parameter;
    }

    @Test
    void aFunctionsReturnValueIsReadAsTheFirstOutParameter() {
        List<ResolvableParam> params = List.of(
            new RuntimeParameter(param("total", ProcedureParameterType.OUT, JavaType.BIG_DECIMAL), Map.of()),
            new RuntimeParameter(param("amount", ProcedureParameterType.IN, JavaType.BIG_DECIMAL),
                Map.of("amount", new BigDecimal("100.00"))));

        Map<?, ?> result = NativeProcedureExecutor.execute(currentSession(), "{? = call add_tax(?)}", params, Map.class);

        assertEquals(0, new BigDecimal("110.00").compareTo((BigDecimal) result.get("total")), String.valueOf(result));
    }

    @Test
    void aFunctionReadingATableSeesTheRowsTheTransactionWrote() {
        employee("Alice", true);
        employee("Bob", false);
        flushAndClear();
        List<ResolvableParam> params = List.of(
            new RuntimeParameter(param("active", ProcedureParameterType.OUT, JavaType.INTEGER), Map.of()));

        Map<?, ?> result = NativeProcedureExecutor.execute(currentSession(), "{? = call count_active_employees()}",
            params, Map.class);

        assertEquals(1, ((Number) result.get("active")).intValue(), String.valueOf(result));
    }

    @Test
    void aFunctionIsCalledFromANativeQuery() throws ReflectiveOperationException {
        WMQueryExecutorImpl executor = new WMQueryExecutorImpl();
        executor.setTemplate(hibernateTemplate);
        Method init = WMQueryExecutorImpl.class.getDeclaredMethod("init");
        init.setAccessible(true);
        init.invoke(executor);

        List<Object> rows = executor.executeRuntimeQuery(
            new RuntimeQuery("select add_tax(100.00) as total", true, QueryType.SELECT, List.of()),
            PageRequest.of(0, 10)).getContent();

        assertEquals(1, rows.size(), String.valueOf(rows));
        Object total = ((Map<?, ?>) rows.get(0)).get("total");
        assertEquals(0, new BigDecimal("110.00").compareTo(new BigDecimal(String.valueOf(total))), String.valueOf(total));
    }

    private static void employee(String name, boolean active) {
        Employee employee = new Employee();
        employee.setName(name);
        employee.setActive(active);
        employee.setSalary(new BigDecimal("1000"));
        hibernateTemplate.save(employee);
    }

    private static void asAnotherClient(String sql) {
        try (Connection connection = sessionFactory.getServiceRegistry().requireService(ConnectionProvider.class)
                .getConnection();
             Statement statement = connection.createStatement()) {
            connection.setAutoCommit(true);
            statement.execute(sql);
        } catch (SQLException e) {
            throw new IllegalStateException(sql, e);
        }
    }
}
