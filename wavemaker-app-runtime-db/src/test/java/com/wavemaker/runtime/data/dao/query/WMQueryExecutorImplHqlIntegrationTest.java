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
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;

import com.wavemaker.runtime.data.dao.query.providers.RuntimeQueryProvider;
import com.wavemaker.runtime.data.model.JavaType;
import com.wavemaker.runtime.data.model.QueryProcedureInput;
import com.wavemaker.runtime.data.model.UpdatableQueryInput;
import com.wavemaker.runtime.data.model.queries.QueryParameter;
import com.wavemaker.runtime.data.model.queries.QueryType;
import com.wavemaker.runtime.data.model.queries.RuntimeQuery;
import com.wavemaker.runtime.data.support.AbstractHibernateIntegrationTest;
import com.wavemaker.runtime.data.support.entity.Department;
import com.wavemaker.runtime.data.support.entity.Employee;
import com.wavemaker.runtime.data.support.entity.TypedRecord;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Covers the "WMQueryExecutor - HQL" scenarios from the runtime-db use-case specification against
 * {@link WMQueryExecutorImpl}'s HQL path: named queries via {@code @NamedQuery} on {@link Employee}, and ad-hoc HQL
 * {@link RuntimeQuery}s with typed parameters (see the section at the end of the class). The native-SQL path lives in
 * {@link WMQueryExecutorImplNativeSqlIntegrationTest}.
 *
 * <p>"hql-param-mismatch-throws": a missing required parameter must throw {@code QueryParameterMismatchException}.
 * That exception class exists in this module but nothing throws it yet - {@code AppRuntimeParameterProvider.getValue}
 * returns {@code null} for a name absent from the params map - so the test is tagged known-bug.
 */
class WMQueryExecutorImplHqlIntegrationTest extends AbstractHibernateIntegrationTest {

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

    private Employee newEmployee(String name, boolean active) {
        Employee employee = new Employee();
        employee.setName(name);
        employee.setActive(active);
        hibernateTemplate.save(employee);
        return employee;
    }

    @Test
    void executeNamedQueryResolvesARegisteredNamedQueryBindsParamsAndReturnsAPage() {
        newEmployee("Carol", true);
        newEmployee("Alice", true);
        newEmployee("Bob", false);
        flushAndClear();

        // Page size 1 against 2 matches, so the total comes from the Employee.byActive__count query.
        Page<Employee> page = executor.executeNamedQuery("Employee.byActive", Map.of("active", true), Employee.class,
            PageRequest.of(0, 1, Sort.by("name")));

        assertEquals(2, page.getTotalElements());
        assertEquals(List.of("Alice"), page.getContent().stream().map(Employee::getName).toList());
    }

    @Test
    void executeNamedQueryCountUsesTheRegisteredCountQueryConventionReturningAScalarLongNotEntities() {
        newEmployee("Alice", true);
        newEmployee("Bob", true);
        newEmployee("Carol", false);
        hibernateTemplate.flush();

        Page<Employee> page = executor.executeNamedQuery(
            new QueryProcedureInput<>("Employee.byActive", Map.of("active", true), Employee.class),
            PageRequest.of(0, 1));

        // Employee.byActive__count is a "select count(*) ..." HQL query - the Page's total comes from that
        // scalar count query (2), not from loading and counting entities, and not from Integer.MAX_VALUE.
        assertEquals(2, page.getTotalElements());
    }

    @Test
    void executeNamedQueryPaginatedRunsBothTheDataQueryAndTheCountQueryAndReturnsTheRightSlice() {
        newEmployee("Alice", true);
        newEmployee("Bob", true);
        newEmployee("Carol", true);
        newEmployee("Dave", false);
        flushAndClear();

        Page<Employee> secondPage = executor.executeNamedQuery(
            new QueryProcedureInput<>("Employee.byActive", Map.of("active", true), Employee.class),
            PageRequest.of(1, 2, Sort.by("name")));

        assertEquals(3, secondPage.getTotalElements());
        assertEquals(List.of("Carol"), secondPage.getContent().stream().map(Employee::getName).toList());
    }

    @Test
    void executeNamedQuerySortedDescendingOrdersTheRows() {
        newEmployee("Alice", true);
        newEmployee("Carol", true);
        newEmployee("Bob", true);
        flushAndClear();

        Page<Employee> page = executor.executeNamedQuery("Employee.byActive", Map.of("active", true), Employee.class,
            PageRequest.of(0, 10, Sort.by(Sort.Order.desc("name"))));

        assertEquals(List.of("Carol", "Bob", "Alice"), page.getContent().stream().map(Employee::getName).toList());
    }

    @Test
    void anUnregisteredNamedQueryThrowsAnExceptionNamingTheUnknownQuery() {
        // With Hibernate 5 this was a raw NullPointerException without the query name, from the lookup of the parameter types
        // of a query that is not registered. The lookup now tolerates it and Hibernate reports the unknown query.
        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class, () -> executor.executeNamedQuery(
            "Employee.doesNotExist", Map.of(), Employee.class, PageRequest.of(0, 10)));

        assertTrue(exception.getMessage() != null && exception.getMessage().contains("Employee.doesNotExist"), exception.getMessage());
    }

    @Test
    void executingANamedUpdateQueryReturnsTheAffectedRowCountNotAPage() {
        newEmployee("Alice", true);
        newEmployee("Bob", true);
        hibernateTemplate.flush();

        int updated = executor.executeNamedQuery(new UpdatableQueryInput("Employee.deactivateAll", Map.of()));
        flushAndClear();

        assertEquals(2, updated);
        Long stillActive = hibernateTemplate.execute(session -> session
            .createQuery("select count(e) from Employee e where e.active = true", Long.class).uniqueResult());
        assertEquals(0L, stillActive);
    }

    @Test
    @Tag("known-bug")
    void aParameterMissingFromTheParamsMapIsRejected() {
        // Known bug (see class javadoc): the query runs with null bound for ":active" and silently matches no rows, so
        // a caller that forgot the parameter gets an empty page instead of an error.
        newEmployee("Alice", true);
        hibernateTemplate.flush();

        assertThrows(com.wavemaker.runtime.data.exception.QueryParameterMismatchException.class,
            () -> executor.executeNamedQuery(
                new QueryProcedureInput<>("Employee.byActive", Map.of(), Employee.class), PageRequest.of(0, 10)));
    }

    // ---- Runtime queries with typed QueryParameters ----
    //
    // These bind real QueryParameters through executeRuntimeQuery, so RuntimeParametersProvider,
    // QueryHelper.prepareParam/convertValue and ParametersProvider.configure all run. Values are given as strings, the
    // way the designer sends them, and converted by the Hibernate-backed converters in JavaTypeConverters.
    // Each query pages with size 1 against 2 matching rows, so the total is only right if the count query binds the
    // same parameters. The same tests for native SQL are in WMQueryExecutorImplNativeSqlIntegrationTest.

    /**
     * Saves, in id order: Alice (active, 45000, 2020-01-15), Alice (inactive, 50000, 2021-06-01), Bob (active, 45000,
     * 2020-01-15) and Carol (inactive, no salary, no hire date). Returns the ids in that order.
     */
    private List<Long> saveTypedParameterFixture() {
        List<Long> ids = List.of(
            newEmployee("Alice", true, "45000", LocalDate.of(2020, 1, 15)),
            newEmployee("Alice", false, "50000", LocalDate.of(2021, 6, 1)),
            newEmployee("Bob", true, "45000", LocalDate.of(2020, 1, 15)),
            newEmployee("Carol", false, null, null));
        flushAndClear();
        return ids;
    }

    private Long newEmployee(String name, boolean active, String salary, LocalDate hireDate) {
        Employee employee = newEmployee(name, active);
        employee.setSalary(salary == null ? null : new BigDecimal(salary));
        employee.setHireDate(hireDate);
        return employee.getId();
    }

    private Page<Object> runWithParameter(String where, QueryParameter parameter) {
        String query = "select e.name as name from Employee e where " + where + " order by e.id";
        return executor.executeRuntimeQuery(
            new RuntimeQuery(query, false, QueryType.SELECT, List.of(parameter)), PageRequest.of(0, 1));
    }

    /** An HQL projection row is a map from alias to value. */
    private static Object valueOf(Object row, String column) {
        return ((Map<?, ?>) row).get(column);
    }

    @Test
    void aStringParameterIsBoundAndCounted() {
        saveTypedParameterFixture();

        Page<Object> page = runWithParameter("e.name = :name", new QueryParameter("name", JavaType.STRING, false, "Alice"));

        assertEquals(2, page.getTotalElements());
        assertEquals("Alice", valueOf(page.getContent().get(0), "name"));
    }

    @Test
    void aBooleanParameterGivenAsAStringIsConvertedAndBound() {
        saveTypedParameterFixture();

        Page<Object> page = runWithParameter("e.active = :active",
            new QueryParameter("active", JavaType.BOOLEAN, false, "true"));

        assertEquals(2, page.getTotalElements());
        assertEquals("Alice", valueOf(page.getContent().get(0), "name"));
    }

    @Test
    void aBigDecimalParameterGivenAsAStringIsConvertedAndBound() {
        saveTypedParameterFixture();

        Page<Object> page = runWithParameter("e.salary = :salary",
            new QueryParameter("salary", JavaType.BIG_DECIMAL, false, "45000.00"));

        assertEquals(2, page.getTotalElements());
        assertEquals("Alice", valueOf(page.getContent().get(0), "name"));
    }

    @Test
    void aDateParameterGivenAsAStringIsConvertedAndBound() {
        saveTypedParameterFixture();

        Page<Object> page = runWithParameter("e.hireDate = :hireDate",
            new QueryParameter("hireDate", JavaType.DATE, false, "2020-01-15"));

        assertEquals(2, page.getTotalElements());
        assertEquals("Alice", valueOf(page.getContent().get(0), "name"));
    }

    // The spec's "hql-date-param-type-binding": Date and LocalDate values, and the other temporal parameter types,
    // bind to their columns without a type mapping error.

    @Test
    void aLocalDateParameterValueIsBound() {
        saveTypedParameterFixture();

        Page<Object> page = runWithParameter("e.hireDate = :hireDate",
            new QueryParameter("hireDate", JavaType.DATE, false, LocalDate.of(2020, 1, 15)));

        assertEquals(2, page.getTotalElements());
        assertEquals("Alice", valueOf(page.getContent().get(0), "name"));
    }

    @Test
    void aJavaSqlDateParameterValueIsBound() {
        saveTypedParameterFixture();

        Page<Object> page = runWithParameter("e.hireDate = :hireDate",
            new QueryParameter("hireDate", JavaType.DATE, false, java.sql.Date.valueOf(LocalDate.of(2020, 1, 15))));

        assertEquals(2, page.getTotalElements());
        assertEquals("Alice", valueOf(page.getContent().get(0), "name"));
    }

    @Test
    void aDateTimeParameterGivenAsAStringIsBoundToALocalDateTimeColumn() {
        saveTypedRecordFixture();

        Page<Object> page = runOnTypedRecords("r.moment = :moment",
            new QueryParameter("moment", JavaType.DATETIME, false, "2024-03-15T10:30:00"));

        assertEquals(1, page.getTotalElements());
        assertEquals("first", valueOf(page.getContent().get(0), "text"));
    }

    @Test
    void aTimestampParameterGivenAsEpochMillisIsBoundToATimestampColumn() {
        saveTypedRecordFixture();

        Page<Object> page = runOnTypedRecords("r.stamp = :stamp",
            new QueryParameter("stamp", JavaType.TIMESTAMP, false, String.valueOf(SECOND_STAMP)));

        assertEquals(1, page.getTotalElements());
        assertEquals("second", valueOf(page.getContent().get(0), "text"));
    }

    private static final long FIRST_STAMP = 1_710_000_000_000L;

    private static final long SECOND_STAMP = 1_720_000_000_000L;

    /** Saves "first" (2024-03-15T10:30, FIRST_STAMP) and "second" (2024-03-16T08:00, SECOND_STAMP). */
    private void saveTypedRecordFixture() {
        newTypedRecord("first", LocalDateTime.of(2024, 3, 15, 10, 30), FIRST_STAMP);
        newTypedRecord("second", LocalDateTime.of(2024, 3, 16, 8, 0), SECOND_STAMP);
        flushAndClear();
    }

    private void newTypedRecord(String text, LocalDateTime moment, long stamp) {
        TypedRecord typedRecord = new TypedRecord();
        typedRecord.setText(text);
        typedRecord.setMoment(moment);
        typedRecord.setStamp(new Timestamp(stamp));
        hibernateTemplate.save(typedRecord);
    }

    private Page<Object> runOnTypedRecords(String where, QueryParameter parameter) {
        String query = "select r.text as text from TypedRecord r where " + where + " order by r.id";
        return executor.executeRuntimeQuery(
            new RuntimeQuery(query, false, QueryType.SELECT, List.of(parameter)), PageRequest.of(0, 10));
    }

    @Test
    void aListParameterExpandsIntoAnInClause() {
        List<Long> ids = saveTypedParameterFixture();
        // Bob's and Carol's ids, as strings.
        List<Object> bobAndCarol = List.of(String.valueOf(ids.get(2)), String.valueOf(ids.get(3)));

        Page<Object> page = runWithParameter("e.id in (:ids)", new QueryParameter("ids", JavaType.LONG, true, bobAndCarol));

        assertEquals(2, page.getTotalElements());
        assertEquals("Bob", valueOf(page.getContent().get(0), "name"));
    }

    @Test
    void aNullParameterIsBoundAsSqlNullAndMatchesNothingWithEquals() {
        saveTypedParameterFixture();

        // "= NULL" never matches in SQL, not even Carol's null salary.
        Page<Object> page = runWithParameter("e.salary = :salary",
            new QueryParameter("salary", JavaType.BIG_DECIMAL, false, null));

        assertEquals(0, page.getTotalElements());
        assertEquals(0, page.getContent().size());
    }

    @Test
    void theSecondPageOfAParameterizedQueryReturnsTheNextRowInOrder() {
        saveTypedParameterFixture();
        RuntimeQuery query = new RuntimeQuery("select e.salary as salary from Employee e where e.name = :name order by e.id", false, QueryType.SELECT,
            List.of(new QueryParameter("name", JavaType.STRING, false, "Alice")));

        Page<Object> firstPage = executor.executeRuntimeQuery(query, PageRequest.of(0, 1));
        Page<Object> secondPage = executor.executeRuntimeQuery(query, PageRequest.of(1, 1));

        assertEquals(2, secondPage.getTotalElements());
        assertEquals(1, secondPage.getContent().size());
        assertEquals(0, new BigDecimal("45000").compareTo((BigDecimal) valueOf(firstPage.getContent().get(0), "salary")));
        assertEquals(0, new BigDecimal("50000").compareTo((BigDecimal) valueOf(secondPage.getContent().get(0), "salary")));
    }

    @Test
    @Tag("known-bug")
    void aSortOnARuntimeHqlQueryThatAlreadyHasOrderByAppliesTheRequestedSort() {
        // Known bug: QueryHelper.applySortingForHqlQuery appends " order by ..." without checking for an existing
        // ORDER BY, so the HQL becomes "... order by e.id desc order by name ASC" and fails to parse. The query's own
        // order (by id, descending) differs from the requested one, so the result shows which one was applied.
        saveTypedParameterFixture();
        RuntimeQuery query = new RuntimeQuery("select e.name as name from Employee e order by e.id desc", false,
            QueryType.SELECT, List.of());

        Page<Object> page = executor.executeRuntimeQuery(query, PageRequest.of(0, 10, Sort.by("name")));

        assertEquals(List.of("Alice", "Alice", "Bob", "Carol"),
            page.getContent().stream().map(row -> valueOf(row, "name")).toList());
    }

    // A select clause without aliases: the rows are maps keyed by the position of each column, as with Hibernate 5.

    @Test
    void anHqlSelectOfSeveralColumnsWithoutAliasesReturnsMapsKeyedByPosition() {
        newEmployee("Alice", true);
        flushAndClear();

        Page<Object> page = executor.executeRuntimeQuery(
            new RuntimeQuery("select e.name, e.active from Employee e", false, QueryType.SELECT, List.of()), PageRequest.of(0, 10));

        assertEquals(1, page.getContent().size());
        Map<?, ?> row = assertInstanceOf(Map.class, page.getContent().get(0));
        assertEquals(Map.of("0", "Alice", "1", true), row);
    }

    @Test
    void anHqlSelectOfOneColumnWithoutAnAliasReturnsMapsKeyedByPosition() {
        newEmployee("Alice", true);
        flushAndClear();

        Page<Object> page = executor.executeRuntimeQuery(
            new RuntimeQuery("select e.name from Employee e", false, QueryType.SELECT, List.of()), PageRequest.of(0, 10));

        assertEquals(1, page.getContent().size());
        Map<?, ?> row = assertInstanceOf(Map.class, page.getContent().get(0));
        assertEquals(Map.of("0", "Alice"), row);
    }

    @Test
    void anHqlQueryWithoutASelectClauseReturnsTheEntities() {
        newEmployee("Alice", true);
        flushAndClear();

        Page<Object> page = executor.executeRuntimeQuery(
            new RuntimeQuery("from Employee e", false, QueryType.SELECT, List.of()), PageRequest.of(0, 10));

        assertEquals(1, page.getContent().size());
        assertEquals("Alice", assertInstanceOf(Employee.class, page.getContent().get(0)).getName());
    }

    @Test
    void anHqlSelectOfAWholeEntityWithoutAnAliasReturnsMapsHoldingTheEntity() {
        newEmployee("Alice", true);
        flushAndClear();

        Page<Object> page = executor.executeRuntimeQuery(
            new RuntimeQuery("select e from Employee e", false, QueryType.SELECT, List.of()), PageRequest.of(0, 10));

        assertEquals(1, page.getContent().size());
        Map<?, ?> row = assertInstanceOf(Map.class, page.getContent().get(0));
        assertEquals("Alice", assertInstanceOf(Employee.class, row.get("0")).getName());
    }

    @Test
    void anHqlSelectNewReturnsTheCreatedObjects() {
        newEmployee("Alice", true);
        flushAndClear();

        Page<Object> page = executor.executeRuntimeQuery(
            new RuntimeQuery("select new java.lang.StringBuilder(e.name) from Employee e", false, QueryType.SELECT, List.of()),
            PageRequest.of(0, 10));

        assertEquals(1, page.getContent().size());
        assertEquals("Alice", assertInstanceOf(StringBuilder.class, page.getContent().get(0)).toString());
    }

    @Test
    void anHqlSelectDistinctNewReturnsTheCreatedObjects() {
        newEmployee("Alice", true);
        flushAndClear();

        Page<Object> page = executor.executeRuntimeQuery(
            new RuntimeQuery("select distinct new java.lang.StringBuilder(e.name) from Employee e", false, QueryType.SELECT, List.of()),
            PageRequest.of(0, 10));

        assertEquals(1, page.getContent().size());
        assertEquals("Alice", assertInstanceOf(StringBuilder.class, page.getContent().get(0)).toString());
    }

    @Test
    void anHqlSelectNewMapReturnsTheMapsItCreates() {
        newEmployee("Alice", true);
        flushAndClear();

        Page<Object> page = executor.executeRuntimeQuery(
            new RuntimeQuery("select new map(e.name as name) from Employee e", false, QueryType.SELECT, List.of()), PageRequest.of(0, 10));

        assertEquals(List.of(Map.of("name", "Alice")), page.getContent());
    }

    @Test
    void aSortedHqlSelectWithoutAliasesReturnsMapsKeyedByPosition() {
        newEmployee("Bob", true);
        newEmployee("Alice", true);
        flushAndClear();

        Page<Object> page = executor.executeRuntimeQuery(
            new RuntimeQuery("select e.name from Employee e", false, QueryType.SELECT, List.of()),
            PageRequest.of(0, 10, Sort.by("e.name")));

        assertEquals(List.of(Map.of("0", "Alice"), Map.of("0", "Bob")), page.getContent());
    }

    @Test
    void anHqlJoinWithoutASelectClauseReturnsArraysThoughASelectClauseIsAddedToRunIt() {
        Department sales = new Department();
        sales.setName("Sales");
        hibernateTemplate.save(sales);
        newEmployee("Alice", true).setDepartment(sales);
        flushAndClear();

        Page<Object> page = executor.executeRuntimeQuery(
            new RuntimeQuery("from Employee e join e.department d", false, QueryType.SELECT, List.of()), PageRequest.of(0, 10));

        assertEquals(1, page.getContent().size());
        Object[] row = assertInstanceOf(Object[].class, page.getContent().get(0));
        assertEquals("Alice", assertInstanceOf(Employee.class, row[0]).getName());
        assertEquals("Sales", assertInstanceOf(Department.class, row[1]).getName());
    }

    @Test
    void anHqlQueryWithAliasesThatDoesNotStartWithSelectReturnsMapsKeyedByAlias() {
        // Hibernate 7 also accepts a select clause at the end of the query, and one after a with clause.
        newEmployee("Alice", true);
        flushAndClear();

        for (String hql : List.of("from Employee e select e.name as name",
            "with names as (select e.name as name from Employee e) select n.name as name from names n")) {
            List<Object> rows = hibernateTemplate.execute(session -> RuntimeQueryProvider.from(
                new RuntimeQuery(hql, false, QueryType.SELECT, List.of()), Object.class).getQuery(session).list());

            assertEquals(List.of(Map.of("name", "Alice")), rows, hql);
        }
    }
}
