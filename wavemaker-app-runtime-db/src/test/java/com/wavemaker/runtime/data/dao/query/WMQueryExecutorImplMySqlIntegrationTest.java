/*******************************************************************************
 * Copyright (C) 2025-2026 WaveMaker, Inc. All Rights Reserved.
 *
 * This software is the confidential and proprietary information of WaveMaker, Inc.
 * You shall not disclose such Confidential Information and shall use it only in accordance with the
 * terms of the source code license agreement you entered into with WaveMaker, Inc.
 ******************************************************************************/
package com.wavemaker.runtime.data.dao.query;

import java.lang.reflect.Method;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;

import com.wavemaker.runtime.data.model.queries.QueryType;
import com.wavemaker.runtime.data.model.queries.RuntimeQuery;
import com.wavemaker.runtime.data.support.AbstractHibernateIntegrationTest;
import com.wavemaker.runtime.data.support.entity.Employee;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link WMQueryExecutorImpl} behaviour that only MySQL has, run only with {@code -Dwm.test.db=mysql}: the
 * {@code uuid()} HQL function (Hibernate's MySQLDialect has it, as WaveMaker's MySQLDialect registers it for older apps),
 * native SQL written with MySQL's backtick quotes,
 * bit(1) booleans in native results and MySQL's case-sensitive table names.
 */
@EnabledIfSystemProperty(named = "wm.test.db", matches = "mysql")
class WMQueryExecutorImplMySqlIntegrationTest extends AbstractHibernateIntegrationTest {

    private WMQueryExecutorImpl executor;

    @BeforeEach
    void createExecutorAndData() throws ReflectiveOperationException {
        executor = new WMQueryExecutorImpl();
        executor.setTemplate(hibernateTemplate);
        Method init = WMQueryExecutorImpl.class.getDeclaredMethod("init");
        init.setAccessible(true);
        init.invoke(executor);

        employee("Alice", true);
        employee("Bob", true);
        employee("Carol", false);
        flushAndClear();
    }

    private static void employee(String name, boolean active) {
        Employee employee = new Employee();
        employee.setName(name);
        employee.setActive(active);
        employee.setSalary(new BigDecimal("1000"));
        hibernateTemplate.save(employee);
    }

    private static RuntimeQuery nativeSelect(String sql) {
        return new RuntimeQuery(sql, true, QueryType.SELECT, List.of());
    }

    @Test
    void theUuidHqlFunctionReturnsANewMySqlUuidPerCall() {
        RuntimeQuery query = new RuntimeQuery("select uuid() as id from Employee e where e.name = 'Alice'", false,
            QueryType.SELECT, List.of());

        Map<?, ?> first = (Map<?, ?>) executor.executeRuntimeQuery(query, PageRequest.of(0, 10)).getContent().get(0);
        Map<?, ?> second = (Map<?, ?>) executor.executeRuntimeQuery(query, PageRequest.of(0, 10)).getContent().get(0);

        String uuid = (String) first.get("id");
        assertTrue(uuid.matches("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}"), uuid);
        assertNotEquals(uuid, second.get("id"));
    }

    @Test
    void aPagedNativeQueryWithBacktickQuotedNamesCountsAndPagesThroughTheWrapper() {
        RuntimeQuery query = nativeSelect("select `name` as `emp_name` from `Employee` where `active` = true "
            + "order by `name`");
        sqlRecorder.clear();

        Page<Object> page = executor.executeRuntimeQuery(query, PageRequest.of(1, 1));

        assertEquals(2, page.getTotalElements());
        assertEquals(List.of(Map.of("emp_name", "Bob")), page.getContent());
        assertTrue(sqlRecorder.statements().stream().anyMatch(sql -> sql.contains(" limit ")),
            String.valueOf(sqlRecorder.statements()));
    }

    @Test
    void aSortedNativeQueryWithBacktickQuotedAliasesSortsTheWrappedQuery() {
        RuntimeQuery query = nativeSelect("select `name` as `emp_name` from `Employee`");

        Page<Object> page = executor.executeRuntimeQuery(query, PageRequest.of(0, 10,
            Sort.by(Sort.Order.desc("emp_name"))));

        assertEquals(List.of(Map.of("emp_name", "Carol"), Map.of("emp_name", "Bob"), Map.of("emp_name", "Alice")),
            page.getContent());
    }

    @Test
    void aBitOneColumnComesBackFromNativeSqlAsABoolean() {
        RuntimeQuery query = nativeSelect("select `active` as `active` from `Employee` where `name` = 'Carol'");

        Page<Object> page = executor.executeRuntimeQuery(query, PageRequest.of(0, 10));

        assertEquals(List.of(Map.of("active", false)), page.getContent());
    }

    @Test
    void aNativeQueryNamingTheTableInTheWrongCaseFails() {
        // MySQL on Linux stores a table as a file named after it (lower_case_table_names=0), so "employee" is not
        // "Employee". HSQLDB and Postgres fold unquoted names and accept either.
        RuntimeQuery query = nativeSelect("select name as `emp_name` from employee");

        RuntimeException exception = assertThrows(RuntimeException.class,
            () -> executor.executeRuntimeQuery(query, PageRequest.of(0, 10)));
        assertTrue(String.valueOf(exception.getMessage()).contains("doesn't exist"), exception.getMessage());
    }
}
