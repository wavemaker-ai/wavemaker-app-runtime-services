/*******************************************************************************
 * Copyright (C) 2025-2026 WaveMaker, Inc. All Rights Reserved.
 *
 * This software is the confidential and proprietary information of WaveMaker, Inc.
 * You shall not disclose such Confidential Information and shall use it only in accordance with the
 * terms of the source code license agreement you entered into with WaveMaker, Inc.
 ******************************************************************************/
package com.wavemaker.runtime.data.dao.util;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import org.hibernate.query.Query;
import org.junit.jupiter.api.Test;

import com.wavemaker.runtime.data.support.AbstractHibernateIntegrationTest;
import com.wavemaker.runtime.data.support.entity.Department;
import com.wavemaker.runtime.data.support.entity.Employee;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Runs the queries that Hibernate 5 accepted and Hibernate 7 rejects, as they were written, through {@link HqlQueries}.
 */
class HqlQueriesIntegrationTest extends AbstractHibernateIntegrationTest {

    private void assertRuns(String hql) {
        assertDoesNotThrow(() -> hibernateTemplate.execute(session -> HqlQueries.create(session, hql).list()), hql);
    }

    @Test
    void aNumberWrittenAsAStringRuns() {
        assertRuns("from Employee e where e.id = '1'");
        assertRuns("from TypedRecord r where r.wholeNumber in ('1', '2')");
        assertRuns("from TypedRecord r where r.amount > '12.5'");
    }

    @Test
    void aDateAndATimestampWrittenAsAStringRun() {
        assertRuns("from Employee e where e.hireDate = '2024-01-15'");
        assertRuns("from TypedRecord r where r.day between '2024-01-01' and '2024-12-31'");
        assertRuns("from TypedRecord r where r.stamp >= '2024-01-15 10:30:00'");
        assertRuns("from TypedRecord r where r.moment = '2024-01-15T10:30'");
    }

    @Test
    void aQueryWithSeveralRootsAndNoSelectRuns() {
        assertRuns("from Employee e, Department d where e.department.id = d.id");
        assertRuns("from Employee e join e.department d");
    }

    @Test
    void theLiteralOfAJoinedEntityGetsItsType() {
        assertRuns("from Employee e join e.department d where d.id = '1'");
    }

    @Test
    void anAssociationComparedWithANumberRuns() {
        assertRuns("from Employee e where e.department = 1");
        assertRuns("from Employee e where e.department in (1, 2)");
    }

    @Test
    void anUpdateWrittenWithFromRuns() {
        String hql = "update from Employee e set e.name = :n where e.id = :id";
        assertDoesNotThrow(() -> hibernateTemplate.execute(session -> HqlQueries.create(session, hql)
            .setParameter("n", "x").setParameter("id", -1L).executeUpdate()), hql);
    }

    @Test
    void aQueryHibernateAcceptsIsNotChanged() {
        assertRuns("from Employee e where e.id = 1");
        assertRuns("from Employee e where e.manager is null");
    }

    @Test
    void aBooleanComparedWithAStringRuns() {
        assertRuns("from Employee e where e.active = 'Y'");
        assertRuns("from TypedRecord r where r.flag in ('true', 'N')");
    }

    @Test
    void aBooleanComparedWithAStringOfAnotherMeaningStillFailsWithTheErrorOfHibernate() {
        assertThrows(RuntimeException.class, () -> hibernateTemplate.execute(session ->
            HqlQueries.create(session, "from Employee e where e.active = 'maybe'").list()));
    }

    @Test
    void theResultTypeIsKept() {
        assertDoesNotThrow(() -> hibernateTemplate.execute(session -> {
            Query<Employee> query = HqlQueries.create(session, "from Employee e where e.id = '1'", Employee.class);
            assertEquals(0, query.list().size());
            return null;
        }));
    }

    @Test
    void anAttributeAlongAnAssociationWithoutAnAliasOrInAFunctionRuns() {
        assertRuns("from Employee e where e.department.id = '1'");
        assertRuns("from Employee where id = '1'");
        assertRuns("from Employee e where year(e.hireDate) = '2024'");
        assertRuns("from Employee e where e.salary > '-1'");
        assertRuns("from Employee e where e.hireDate = '2024-01-15 00:00:00'");
        assertRuns("from Employee e where e.department.id in (select d.id from Department d where d.id = '1')");
    }

    @Test
    void aQueryOfSeveralRootsRunForOneEntityKeepsItsRowsOfThatEntity() {
        Department sales = department("Sales");
        employee("Ann", "100", "2024-01-15", true, sales);
        flushAndClear();

        List<Employee> employees = hibernateTemplate.execute(session ->
            HqlQueries.create(session, "from Employee e join e.department d", Employee.class).list());
        List<?> rows = hibernateTemplate.execute(session -> HqlQueries.create(session, "from Employee e join e.department d").list());

        assertEquals("Ann", employees.get(0).getName());
        assertEquals(2, ((Object[]) rows.get(0)).length, "without a result type each row has the employee and the department");
    }

    @Test
    void aRewriteThatHibernateRejectsIsNotUsedAndTheTransactionIsNotMarkedForRollback() {
        // the literal is rewritten, but e.name = 1 is still rejected, so the query stays as it is written
        String hql = "from Employee e where e.salary = '1' and e.name = 1";

        assertEquals(hql, new LegacyHqlMode().upgrade(sessionFactory, hql, null));
        assertFalse(transactionStatus.isRollbackOnly());
    }

    /**
     * Each query, as Hibernate 5 ran it, returns the rows of its typed form, in which the database got the values the strings were
     * converted to.
     */
    @Test
    void theRewrittenQueriesReturnTheRowsOfTheirTypedForm() {
        Department sales = department("Sales");
        Employee ann = employee("Ann", "100", "2024-01-15", true, sales);
        employee("Bob", "200", "2024-03-01", false, sales);
        employee("Cy", "300", "2023-06-30", true, null);
        flushAndClear();

        assertSameRows("from Employee e where e.hireDate = '2024-01-15'", "from Employee e where e.hireDate = :v",
            Map.of("v", LocalDate.parse("2024-01-15")));
        assertSameRows("from Employee e where e.hireDate = '2024-01-15 00:00:00'", "from Employee e where e.hireDate = :v",
            Map.of("v", LocalDate.parse("2024-01-15")));
        assertSameRows("from Employee e where e.hireDate between '2024-01-01' and '2024-12-31'",
            "from Employee e where e.hireDate between :a and :b", Map.of("a", LocalDate.parse("2024-01-01"), "b", LocalDate.parse("2024-12-31")));
        assertSameRows("from Employee e where e.salary > '150'", "from Employee e where e.salary > :v", Map.of("v", new BigDecimal("150")));
        assertSameRows("from Employee e where e.salary > '-1'", "from Employee e where e.salary > :v", Map.of("v", new BigDecimal("-1")));
        assertSameRows("from Employee e where e.active = 'Y'", "from Employee e where e.active = :v", Map.of("v", true));
        assertSameRows("from Employee e where e.active in ('N')", "from Employee e where e.active = :v", Map.of("v", false));
        assertSameRows("from Employee e where e.department.id = '" + sales.getId() + "'", "from Employee e where e.department.id = :v",
            Map.of("v", sales.getId()));
        assertSameRows("from Employee where id = '" + ann.getId() + "'", "from Employee e where e.id = :v", Map.of("v", ann.getId()));
        assertSameRows("from Employee e where year(e.hireDate) = '2024'", "from Employee e where year(e.hireDate) = :v", Map.of("v", 2024));
        assertSameRows("from Employee e where e.department = " + sales.getId(), "from Employee e where e.department.id = :v",
            Map.of("v", sales.getId()));
        assertSameRows("from Employee e where e.manager = null", "from Employee e where e.manager is null", Map.of());
        assertSameRows("from Employee e where e.id in (select x.id from Employee x where x.salary >= '200')",
            "from Employee e where e.id in (select x.id from Employee x where x.salary >= :v)", Map.of("v", new BigDecimal("200")));
    }

    private void assertSameRows(String legacyHql, String typedHql, Map<String, Object> parameters) {
        List<String> legacy = hibernateTemplate.execute(session -> names(HqlQueries.create(session, legacyHql, Employee.class).list()));
        List<String> typed = hibernateTemplate.execute(session -> {
            Query<Employee> query = session.createQuery(typedHql, Employee.class);
            parameters.forEach(query::setParameter);
            return names(query.list());
        });
        assertFalse(typed.isEmpty(), typedHql);
        assertEquals(typed, legacy, legacyHql);
    }

    private static List<String> names(List<Employee> employees) {
        return employees.stream().map(Employee::getName).sorted().toList();
    }

    private Department department(String name) {
        Department department = new Department();
        department.setName(name);
        hibernateTemplate.persist(department);
        return department;
    }

    private Employee employee(String name, String salary, String hireDate, boolean active, Department department) {
        Employee employee = new Employee();
        employee.setName(name);
        employee.setSalary(new BigDecimal(salary));
        employee.setHireDate(LocalDate.parse(hireDate));
        employee.setActive(active);
        employee.setDepartment(department);
        hibernateTemplate.persist(employee);
        return employee;
    }
}
