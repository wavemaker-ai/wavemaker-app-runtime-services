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
import java.sql.Date;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;

import com.wavemaker.runtime.data.annotations.ColumnAlias;
import com.wavemaker.runtime.data.exception.EntityNotFoundException;
import com.wavemaker.runtime.data.model.QueryProcedureInput;
import com.wavemaker.runtime.data.support.AbstractHibernateIntegrationTest;
import com.wavemaker.runtime.data.support.entity.Employee;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * SELECT named queries the way an app's data service runs them. Its {@code <serviceId>-queries.hbm.xml} holds each
 * query, together with a {@code <name>__count} query for a paginated result and a {@code <name>__identifier} query
 * when the response has identifier columns, and its response class has fields that carry {@code @ColumnAlias}. The
 * service calls {@link WMQueryExecutor#executeNamedQuery(String, Map, Class, org.springframework.data.domain.Pageable)}
 * for the paginated result, and fetches a single row through the identifier query (for a Blob download). These tests
 * make those calls against the queries in {@code named-select-queries.hbm.xml}, which has the same format.
 *
 * <p>The SELECT tests in the HQL and native SQL test classes use {@code @NamedQuery} annotations instead, so they
 * never load a query, its count query or its parameter types from a queries file.
 */
class WMQueryExecutorImplNamedSelectQueriesIntegrationTest extends AbstractHibernateIntegrationTest {

    private WMQueryExecutorImpl executor;

    @BeforeEach
    void createExecutor() throws ReflectiveOperationException {
        executor = new WMQueryExecutorImpl();
        executor.setTemplate(hibernateTemplate);
        // init() is a private @PostConstruct method - there is no Spring container here to invoke it.
        Method init = WMQueryExecutorImpl.class.getDeclaredMethod("init");
        init.setAccessible(true);
        init.invoke(executor);
    }

    /** The response class of employeesByActive. */
    public static class EmployeesByActiveResponse {
        @ColumnAlias("id")
        private Long id;
        @ColumnAlias("name")
        private String name;
        @ColumnAlias("salary")
        private BigDecimal salary;
        @ColumnAlias("hireDate")
        private Date hireDate;

        public Long getId() {
            return id;
        }

        public void setId(Long id) {
            this.id = id;
        }

        public String getName() {
            return name;
        }

        public void setName(String name) {
            this.name = name;
        }

        public BigDecimal getSalary() {
            return salary;
        }

        public void setSalary(BigDecimal salary) {
            this.salary = salary;
        }

        public Date getHireDate() {
            return hireDate;
        }

        public void setHireDate(Date hireDate) {
            this.hireDate = hireDate;
        }
    }

    /** The response class of hqlEmployeeNamesByActive. */
    public static class HqlEmployeeNamesByActiveResponse {
        @ColumnAlias("name")
        private String name;
        @ColumnAlias("salary")
        private BigDecimal salary;

        public String getName() {
            return name;
        }

        public void setName(String name) {
            this.name = name;
        }

        public BigDecimal getSalary() {
            return salary;
        }

        public void setSalary(BigDecimal salary) {
            this.salary = salary;
        }
    }

    private Long saveEmployee(String name, String salary, LocalDate hireDate, boolean active) {
        Employee employee = new Employee();
        employee.setName(name);
        employee.setSalary(new BigDecimal(salary));
        employee.setHireDate(hireDate);
        employee.setActive(active);
        hibernateTemplate.save(employee);
        return employee.getId();
    }

    private void saveThreeActiveEmployeesAndOneInactive() {
        saveEmployee("Alice", "100.50", LocalDate.of(2020, 1, 15), true);
        saveEmployee("Bob", "200", LocalDate.of(2021, 2, 20), true);
        saveEmployee("Carol", "300", LocalDate.of(2022, 3, 25), true);
        saveEmployee("Dave", "400", LocalDate.of(2023, 4, 30), false);
        flushAndClear();
    }

    private static Map<String, Object> params(Object... namesAndValues) {
        Map<String, Object> params = new HashMap<>();
        for (int i = 0; i < namesAndValues.length; i += 2) {
            params.put((String) namesAndValues[i], namesAndValues[i + 1]);
        }
        return params;
    }

    @Test
    void aNativeSelectMapsEachRowOntoTheGeneratedResponseClass() {
        Long aliceId = saveEmployee("Alice", "100.50", LocalDate.of(2020, 1, 15), true);
        saveEmployee("Dave", "400", LocalDate.of(2023, 4, 30), false);
        flushAndClear();

        Page<EmployeesByActiveResponse> page = executor.executeNamedQuery("employeesByActive",
            params("active", true), EmployeesByActiveResponse.class, PageRequest.of(0, 10));

        assertEquals(1, page.getContent().size());
        EmployeesByActiveResponse alice = page.getContent().get(0);
        assertEquals(aliceId, alice.getId());
        assertEquals("Alice", alice.getName());
        assertEquals(0, new BigDecimal("100.50").compareTo(alice.getSalary()));
        assertEquals(Date.valueOf("2020-01-15"), alice.getHireDate());
    }

    @Test
    void aNativeSelectTakesItsTotalFromTheGeneratedCountQueryAndPagesTheRows() {
        saveThreeActiveEmployeesAndOneInactive();

        Page<EmployeesByActiveResponse> firstPage = executor.executeNamedQuery("employeesByActive",
            params("active", true), EmployeesByActiveResponse.class, PageRequest.of(0, 2));
        Page<EmployeesByActiveResponse> secondPage = executor.executeNamedQuery("employeesByActive",
            params("active", true), EmployeesByActiveResponse.class, PageRequest.of(1, 2));

        assertEquals(3, firstPage.getTotalElements());
        assertEquals(2, firstPage.getTotalPages());
        assertEquals(2, firstPage.getContent().size());
        assertEquals(1, secondPage.getContent().size());
        List<String> allNames = List.of(firstPage, secondPage).stream()
            .flatMap(page -> page.getContent().stream())
            .map(EmployeesByActiveResponse::getName)
            .sorted(Comparator.naturalOrder())
            .toList();
        assertEquals(List.of("Alice", "Bob", "Carol"), allNames);
    }

    /** The __identifier query for the database: the column in the dialect's quotes. */
    private static String identifierQuery() {
        return isMySql() ? "employeesByActive__identifierMySql" : "employeesByActive__identifier";
    }

    @Test
    void theGeneratedIdentifierQueryFetchesTheOneRowWithThatId() {
        saveThreeActiveEmployeesAndOneInactive();
        Long bobId = saveEmployee("Bob2", "250", LocalDate.of(2024, 5, 5), true);
        flushAndClear();

        // As the generated get<Blob>ContentFor<Query>() method does: the query's own parameters plus the row's id.
        EmployeesByActiveResponse row = executor.executeNamedQuery(new QueryProcedureInput<>(
            identifierQuery(), params("active", true, "id", bobId),
            EmployeesByActiveResponse.class));

        assertEquals(bobId, row.getId());
        assertEquals("Bob2", row.getName());
        assertEquals(Date.valueOf("2024-05-05"), row.getHireDate());
    }

    @Test
    void theGeneratedIdentifierQueryThrowsEntityNotFoundForAnIdOutsideTheQuerysRows() {
        Long inactiveId = saveEmployee("Dave", "400", LocalDate.of(2023, 4, 30), false);
        flushAndClear();

        // The row exists, but not among the rows the query returns for active = true.
        assertThrows(EntityNotFoundException.class, () -> executor.executeNamedQuery(new QueryProcedureInput<>(
            identifierQuery(), params("active", true, "id", inactiveId),
            EmployeesByActiveResponse.class)));
    }

    @Test
    void anHqlSelectMapsRowsOntoTheGeneratedResponseClassAndTakesItsTotalFromTheGeneratedCountQuery() {
        saveThreeActiveEmployeesAndOneInactive();

        Page<HqlEmployeeNamesByActiveResponse> page = executor.executeNamedQuery(
            "hqlEmployeeNamesByActive", params("active", false),
            HqlEmployeeNamesByActiveResponse.class, PageRequest.of(0, 10));

        assertEquals(1, page.getTotalElements());
        HqlEmployeeNamesByActiveResponse dave = page.getContent().get(0);
        assertEquals("Dave", dave.getName());
        assertEquals(0, new BigDecimal("400").compareTo(dave.getSalary()));
    }
}
