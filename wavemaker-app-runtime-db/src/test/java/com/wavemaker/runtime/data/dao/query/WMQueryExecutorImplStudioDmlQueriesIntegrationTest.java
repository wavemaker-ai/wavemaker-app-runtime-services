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
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.Map;

import org.hibernate.type.BasicType;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;

import com.wavemaker.runtime.data.dao.query.types.ParameterTypeResolver;
import com.wavemaker.runtime.data.dao.query.types.SessionBackedParameterResolver;
import com.wavemaker.runtime.data.support.AbstractHibernateIntegrationTest;
import com.wavemaker.runtime.data.support.ServerVariables;
import com.wavemaker.runtime.data.support.entity.Employee;
import com.wavemaker.runtime.data.support.entity.TypedRecord;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Insert, update and delete queries the way a Studio app runs them. Studio writes each query into
 * {@code <serviceId>-queries.hbm.xml} and generates a service method that puts the caller's values in a map and calls
 * {@link WMQueryExecutor#executeNamedQueryForUpdate(String, Map)}, returning the affected row count. These tests make
 * that same call against the queries in {@code studio-dml-queries.hbm.xml}, written in the generated shape, and check
 * both the returned count and what the database holds afterwards.
 *
 * <p>Two things only this path exercises: the parameter types come from the file's {@code <query-param>} entries
 * (resolved by {@link SessionBackedParameterResolver}), and a SERVER variable parameter, which the generated service
 * never puts in the map, is filled in at execution time from its renamed {@code SERVER__<variable>__<param>} name.
 * For a native query Hibernate 7 keeps no {@code <query-param>} types, so the resolver reads them from the query file
 * itself.
 */
class WMQueryExecutorImplStudioDmlQueriesIntegrationTest extends AbstractHibernateIntegrationTest {

    // Above any id Hibernate's sequence hands out to the employees saved below.
    private static final long NEW_ID = 9001L;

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

    @AfterEach
    void resetServerVariables() {
        ServerVariables.reset();
    }

    private Long saveEmployee(String name, String salary, LocalDate hireDate, boolean active) {
        Employee employee = new Employee();
        employee.setName(name);
        employee.setSalary(salary == null ? null : new BigDecimal(salary));
        employee.setHireDate(hireDate);
        employee.setActive(active);
        hibernateTemplate.save(employee);
        return employee.getId();
    }

    private Employee reload(Long id) {
        flushAndClear();
        return hibernateTemplate.get(Employee.class, id);
    }

    private static Map<String, Object> params(Object... namesAndValues) {
        // HashMap rather than Map.of, which rejects the null values a generated service passes for empty fields.
        Map<String, Object> params = new HashMap<>();
        for (int i = 0; i < namesAndValues.length; i += 2) {
            params.put((String) namesAndValues[i], namesAndValues[i + 1]);
        }
        return params;
    }

    @Test
    void aNativeInsertReturnsOneAndStoresEveryParameterValue() {
        int inserted = executor.executeNamedQueryForUpdate("studioInsertEmployee", params(
            "id", NEW_ID, "name", "Alice", "salary", new BigDecimal("4500.50"),
            "hireDate", Date.valueOf("2024-03-15"), "active", true));

        assertEquals(1, inserted);
        Employee stored = reload(NEW_ID);
        assertEquals("Alice", stored.getName());
        assertEquals(0, new BigDecimal("4500.50").compareTo(stored.getSalary()));
        // The java.sql.Date value, declared as such in <query-param>, lands in the LocalDate column unchanged.
        assertEquals(LocalDate.of(2024, 3, 15), stored.getHireDate());
        assertEquals(Boolean.TRUE, stored.getActive());
    }

    @Test
    void aNativeInsertWithANullParameterStoresNull() {
        int inserted = executor.executeNamedQueryForUpdate("studioInsertEmployee", params(
            "id", NEW_ID, "name", "Bob", "salary", null, "hireDate", null, "active", false));

        assertEquals(1, inserted);
        Employee stored = reload(NEW_ID);
        assertNull(stored.getSalary());
        assertNull(stored.getHireDate());
    }

    @Test
    void aNativeInsertThatReusesAnExistingIdFails() {
        Long existingId = saveEmployee("Alice", "100", null, true);
        flushAndClear();

        // The database rejects the duplicate primary key. Nothing is checked afterwards in this transaction:
        // Postgres refuses every further statement in a transaction once one has failed.
        Map<String, Object> duplicate = params(
            "id", existingId, "name", "Duplicate", "salary", null, "hireDate", null, "active", true);
        assertThrows(DataIntegrityViolationException.class,
            () -> executor.executeNamedQueryForUpdate("studioInsertEmployee", duplicate));
    }

    @Test
    void aServerVariableParameterIsFilledInAtExecutionWithoutTheCallerPassingIt() {
        ServerVariables.use(variableName -> "user_name".equals(variableName) ? "alice@example.com" : null);

        // As in the generated service: only the prompt parameters are in the map, not SERVER__user_name__name.
        int inserted = executor.executeNamedQueryForUpdate("studioInsertEmployeeForCurrentUser",
            params("id", NEW_ID, "active", true));

        assertEquals(1, inserted);
        assertEquals("alice@example.com", reload(NEW_ID).getName());
    }

    @Test
    void aServerVariableParameterValuePassedByTheCallerIsUsedInsteadOfTheServerValue() {
        ServerVariables.use(variableName -> "user_name".equals(variableName) ? "alice@example.com" : null);

        // The server value is looked up only when the parameter is missing or null. Browsers cannot reach this: the
        // generated controller has no argument for a SERVER parameter, so only app code calling the executor
        // directly (a scheduled job, an import) can pass one, and its explicit value is used as-is.
        int inserted = executor.executeNamedQueryForUpdate("studioInsertEmployeeForCurrentUser",
            params("id", NEW_ID, "SERVER__user_name__name", "system", "active", true));

        assertEquals(1, inserted);
        assertEquals("system", reload(NEW_ID).getName());
    }

    @Test
    void aServerVariableWithNoValueBecauseNobodyIsLoggedInStoresNullWithoutFailing() {
        // SecurityService.getUserName() returns null when the request has no authenticated user.
        ServerVariables.use(variableName -> null);

        int inserted = executor.executeNamedQueryForUpdate("studioInsertEmployeeForCurrentUser",
            params("id", NEW_ID, "active", true));

        assertEquals(1, inserted);
        assertNull(reload(NEW_ID).getName());
    }

    @Test
    void theDateDateTimeAndTimestampServerVariablesAreStoredInTheirColumns() {
        // Returns the same types as DefaultServerVariableValueProvider (wavemaker-app-runtime-core, not a dependency
        // of this module) does for these names.
        ServerVariables.use(variableName -> switch (variableName) {
            case "date" -> new Date(System.currentTimeMillis());
            case "date_time" -> LocalDateTime.now();
            case "timestamp" -> new Timestamp(System.currentTimeMillis());
            default -> null;
        });
        LocalDateTime before = LocalDateTime.now().truncatedTo(ChronoUnit.MILLIS);

        int inserted = executor.executeNamedQueryForUpdate("studioInsertTypedRecordWithServerDateTimes",
            params("id", NEW_ID));

        LocalDateTime after = LocalDateTime.now().plus(1, ChronoUnit.MILLIS);
        assertEquals(1, inserted);
        flushAndClear();
        TypedRecord stored = hibernateTemplate.get(TypedRecord.class, NEW_ID);
        assertBetween(before.toLocalDate(), stored.getDay(), after.toLocalDate());
        assertBetween(before, stored.getMoment(), after);
        assertBetween(before, stored.getStamp().toLocalDateTime(), after);
    }

    private static <T extends Comparable<? super T>> void assertBetween(T from, T actual, T to) {
        assertTrue(actual.compareTo(from) >= 0 && actual.compareTo(to) <= 0,
            actual + " is not between " + from + " and " + to);
    }

    @Test
    void aNativeUpdateChangesOnlyTheMatchingRowsAndReturnsTheirCount() {
        Long alice = saveEmployee("Alice", "100", null, true);
        Long secondAlice = saveEmployee("Alice", "200", null, false);
        Long bob = saveEmployee("Bob", "300", null, true);
        flushAndClear();

        int updated = executor.executeNamedQueryForUpdate("studioUpdateSalaryByName",
            params("salary", new BigDecimal("999"), "name", "Alice"));

        assertEquals(2, updated);
        assertEquals(0, new BigDecimal("999").compareTo(reload(alice).getSalary()));
        assertEquals(0, new BigDecimal("999").compareTo(reload(secondAlice).getSalary()));
        assertEquals(0, new BigDecimal("300").compareTo(reload(bob).getSalary()));
    }

    @Test
    void aNativeUpdateThatMatchesNoRowReturnsZeroAndChangesNothing() {
        Long bob = saveEmployee("Bob", "300", null, true);
        flushAndClear();

        int updated = executor.executeNamedQueryForUpdate("studioUpdateSalaryByName",
            params("salary", new BigDecimal("999"), "name", "Nobody"));

        assertEquals(0, updated);
        assertEquals(0, new BigDecimal("300").compareTo(reload(bob).getSalary()));
    }

    @Test
    void aNativeDeleteRemovesOnlyTheMatchingRowsAndReturnsTheirCount() {
        Long active = saveEmployee("Alice", "100", null, true);
        Long firstInactive = saveEmployee("Bob", "200", null, false);
        Long secondInactive = saveEmployee("Carol", "300", null, false);
        flushAndClear();

        int deleted = executor.executeNamedQueryForUpdate("studioDeleteByActive", params("active", false));

        assertEquals(2, deleted);
        assertNull(reload(firstInactive));
        assertNull(reload(secondInactive));
        assertEquals("Alice", reload(active).getName());
    }

    @Test
    void aNativeDeleteThatMatchesNoRowReturnsZeroAndKeepsEveryRow() {
        Long alice = saveEmployee("Alice", "100", null, true);
        flushAndClear();

        int deleted = executor.executeNamedQueryForUpdate("studioDeleteByActive", params("active", false));

        assertEquals(0, deleted);
        assertEquals("Alice", reload(alice).getName());
    }

    @Test
    void anHqlUpdateWithParametersChangesOnlyTheMatchingRows() {
        Long alice = saveEmployee("Alice", "100", null, true);
        Long bob = saveEmployee("Bob", "200", null, true);
        flushAndClear();

        int updated = executor.executeNamedQueryForUpdate("studioHqlUpdateActiveByName",
            params("active", false, "name", "Alice"));

        assertEquals(1, updated);
        assertEquals(Boolean.FALSE, reload(alice).getActive());
        assertEquals(Boolean.TRUE, reload(bob).getActive());
    }

    @Test
    void anHqlDeleteBindsTheDeclaredDateTypeAndRemovesOnlyEarlierRows() {
        Long hired2019 = saveEmployee("Alice", "100", LocalDate.of(2019, 6, 1), true);
        Long hired2021 = saveEmployee("Bob", "200", LocalDate.of(2021, 6, 1), true);
        Long hired2023 = saveEmployee("Carol", "300", LocalDate.of(2023, 6, 1), true);
        flushAndClear();

        // Studio declares an HQL parameter with its entity attribute's Java type - here Employee.hireDate's LocalDate.
        // Hibernate 6+ rejects an argument of another type, e.g. a java.sql.Date for a LocalDate attribute.
        int deleted = executor.executeNamedQueryForUpdate("studioHqlDeleteHiredBefore",
            params("hireDate", LocalDate.of(2022, 1, 1)));

        assertEquals(2, deleted);
        assertNull(reload(hired2019));
        assertNull(reload(hired2021));
        assertEquals("Carol", reload(hired2023).getName());
    }

    @Test
    void theParameterTypesOfAnHqlQueryComeFromItsQueryParamEntries() {
        SessionBackedParameterResolver resolvers = new SessionBackedParameterResolver(sessionFactory);

        ParameterTypeResolver update = resolvers.getResolver("studioHqlUpdateActiveByName");
        assertEquals(Boolean.class, update.resolveType("active").map(BasicType::getJavaType).orElseThrow());
        assertEquals(String.class, update.resolveType("name").map(BasicType::getJavaType).orElseThrow());
        assertEquals(LocalDate.class, resolvers.getResolver("studioHqlDeleteHiredBefore")
            .resolveType("hireDate").map(BasicType::getJavaType).orElseThrow());
    }

    @Test
    void theQueryParamTypesOfANativeQueryAreResolved() {
        // Hibernate 7 reads the <query-param> types of a native <sql-query> at boot but its NamedNativeQueryMemento
        // keeps none, so the resolver reads them from the query file (Hibernate 5 kept them).
        ParameterTypeResolver resolver = new SessionBackedParameterResolver(sessionFactory)
            .getResolver("studioInsertEmployee");

        assertEquals(Long.class, resolver.resolveType("id").map(BasicType::getJavaType).orElseThrow());
        assertEquals(Date.class, resolver.resolveType("hireDate").map(BasicType::getJavaType).orElseThrow());
    }

    @Test
    void aNullParameterOfANativeQueryIsBoundWithItsDeclaredTypeWhereNothingElseGivesIt() {
        // In "(:hireDate is null or hireDate > :hireDate)" a null has no Java type to infer from and nothing around
        // the first :hireDate gives the database one, so only the declared java.sql.Date can. Without it Postgres
        // fails with "could not determine data type of parameter $2".
        Long hired2019 = saveEmployee("Alice", "100", LocalDate.of(2019, 6, 1), true);
        Long hired2023 = saveEmployee("Bob", "200", LocalDate.of(2023, 6, 1), true);
        flushAndClear();

        int updated = executor.executeNamedQueryForUpdate("studioUpdateActiveHiredAfterOptional",
            params("active", false, "hireDate", null));

        // A null filter means every row.
        assertEquals(2, updated);
        assertEquals(Boolean.FALSE, reload(hired2019).getActive());
        assertEquals(Boolean.FALSE, reload(hired2023).getActive());
    }
}
