/*******************************************************************************
 * Copyright (C) 2025-2026 WaveMaker, Inc. All Rights Reserved.
 *
 * This software is the confidential and proprietary information of WaveMaker, Inc.
 * You shall not disclose such Confidential Information and shall use it only in accordance with the
 * terms of the source code license agreement you entered into with WaveMaker, Inc.
 ******************************************************************************/
package com.wavemaker.runtime.data.hql;

import java.time.LocalDate;

import org.hibernate.QueryException;
import org.hibernate.query.SemanticException;
import org.junit.jupiter.api.Test;

import com.wavemaker.runtime.data.support.AbstractHibernateIntegrationTest;
import com.wavemaker.runtime.data.support.entity.Employee;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Documents the strictness of Hibernate 7's semantic query model (SQM) for the HQL shapes that Hibernate 5 accepted.
 * Each rejected shape is paired with the rewrite that is accepted, so a failing named or user query can be fixed the
 * same way.
 *
 * <p>The tests only compile the query ({@code createQuery}); that is where SQM validation happens, and it is also
 * what happens for the named queries when the session factory starts.
 */
class SqmStrictnessIntegrationTest extends AbstractHibernateIntegrationTest {

    // Without a where clause the comma join is a cross join, and it is rejected in the same way.
    @Test
    void implicitCrossJoinWithoutWhereAndWithoutSelectClauseIsRejected() {
        assertRejected("from Employee e, Department d");
    }

    @Test
    void joinWithoutWhereAndWithoutSelectClauseIsRejected() {
        assertRejected("from Employee e join e.department d");
    }

    @Test
    void theRewrittenFormsWithoutWhereAreAccepted() {
        assertDoesNotThrow(() -> hibernateTemplate.execute(session -> session.createQuery(
            "select e, d from Employee e, Department d").list()));
        assertDoesNotThrow(() -> hibernateTemplate.execute(session -> session.createQuery(
            "select e, d from Employee e join e.department d").list()));
        assertDoesNotThrow(() -> hibernateTemplate.execute(session -> session.createQuery(
            "select e, d from Employee e, Department d order by e.name").list()));
    }

    // The forms the upgrade rewrites a number or a date written as a string to, one for each type of attribute.
    // They are run for every type, as the type of the attribute decides which form Hibernate 7 accepts.
    private void assertAccepted(String hql) {
        assertDoesNotThrow(() -> hibernateTemplate.execute(session -> session.createQuery(hql).list()), hql);
    }

    @Test
    void dateAttributeAcceptsTheJdbcDateLiteral() {
        assertAccepted("from TypedRecord r where r.day = {d '2024-01-15'}");
        assertAccepted("from TypedRecord r where r.day between {d '2024-01-01'} and {d '2024-12-31'}");
        assertAccepted("from TypedRecord r where r.day in ({d '2024-01-15'}, {d '2024-02-01'})");
        assertAccepted("from TypedRecord r where {d '2024-01-15'} < r.day");
    }

    @Test
    void timestampAttributesAcceptTheJdbcTimestampLiteral() {
        assertAccepted("from TypedRecord r where r.stamp = {ts '2024-01-15 10:30:00'}");
        assertAccepted("from TypedRecord r where r.stamp >= {ts '2024-01-15 00:00:00'}");
        assertAccepted("from TypedRecord r where r.moment = {ts '2024-01-15 10:30:00'}");
        assertAccepted("from TypedRecord r where r.moment between {ts '2024-01-01 00:00:00'} and {ts '2024-12-31 23:59:59'}");
    }

    @Test
    void numberAttributesAcceptANumberLiteral() {
        assertAccepted("from TypedRecord r where r.id = 1");
        assertAccepted("from TypedRecord r where r.wholeNumber = 1");
        assertAccepted("from TypedRecord r where r.smallNumber = 1");
        assertAccepted("from TypedRecord r where r.amount = 12.5");
        assertAccepted("from TypedRecord r where r.ratio = 1.5");
        assertAccepted("from TypedRecord r where r.id in (1, 2)");
    }

    @Test
    void aStringAttributeAcceptsAStringThatLooksLikeANumberOrADate() {
        assertAccepted("from TypedRecord r where r.text = '10106'");
        assertAccepted("from TypedRecord r where r.text = '2024-01-15'");
    }

    // 7.0 rule: createQuery(String) without a result type rejects a query with several roots and no select clause.
    @Test
    void implicitCrossJoinWithoutSelectClauseIsRejected() {
        assertRejected("from Employee e, Department d where e.department.id = d.id");
    }

    @Test
    void implicitCrossJoinWithExplicitSelectAndResultTypeIsAccepted() {
        assertDoesNotThrow(() -> hibernateTemplate.execute(session -> session.createQuery(
            "select e from Employee e, Department d where e.department.id = d.id", Employee.class).list()));
    }

    @Test
    void explicitJoinIsAccepted() {
        assertDoesNotThrow(() -> hibernateTemplate.execute(session -> session.createQuery(
            "select e from Employee e join e.department d", Employee.class).list()));
    }

    // Type checks: Hibernate 5 coerced the string literal, 6.2 and later do not.
    @Test
    void numericIdComparedWithStringLiteralIsRejected() {
        assertRejected("from Employee e where e.id = '1'");
    }

    @Test
    void dateComparedWithStringLiteralIsRejected() {
        assertRejected("from Employee e where e.hireDate = '2024-01-15'");
    }

    @Test
    void dateComparedWithBoundDateParameterIsAccepted() {
        assertDoesNotThrow(() -> hibernateTemplate.execute(session -> session.createQuery(
                "from Employee e where e.hireDate = :hired", Employee.class)
            .setParameter("hired", LocalDate.of(2024, 1, 15)).list()));
    }

    @Test
    void booleanComparedWithStringLiteralIsRejected() {
        // Employee.active is a plain Boolean, so a string is rejected (an attribute mapped through a converter may accept it).
        // A Boolean-typed attribute needs a boolean literal.
        assertRejected("from Employee e where e.active = 'Y'");
    }

    @Test
    void booleanComparedWithBooleanLiteralIsAccepted() {
        assertDoesNotThrow(() -> hibernateTemplate.execute(session -> session.createQuery(
            "from Employee e where e.active = true", Employee.class).list()));
    }

    // 6.3 rule: '= null' is not a valid comparison, 'is null' is.
    @Test
    void isNullIsAccepted() {
        assertDoesNotThrow(() -> hibernateTemplate.execute(session -> session.createQuery(
            "from Employee e where e.manager is null", Employee.class).list()));
    }

    @Test
    void equalsNullIsStillAcceptedOnThisHibernateLine() {
        // '= null' compiles on the Hibernate version in this build. Pinned so a change is noticed.
        assertDoesNotThrow(() -> hibernateTemplate.execute(session -> session.createQuery(
            "from Employee e where e.manager = null", Employee.class).list()));
    }

    // Hibernate 5 compared an association with its id written as a number.
    @Test
    void associationComparedWithNumberLiteralIsRejected() {
        assertRejected("from Employee e where e.department = 1");
    }

    @Test
    void associationIdComparedWithNumberLiteralIsAccepted() {
        assertDoesNotThrow(() -> hibernateTemplate.execute(session -> session.createQuery(
            "from Employee e where e.department.id = 1", Employee.class).list()));
    }

    // Hibernate 5 accepted an optional from after update.
    @Test
    void updateFromIsRejected() {
        String hql = "update from Employee e set e.name = :n where e.id = :id";
        RuntimeException thrown = assertThrows(RuntimeException.class,
            () -> hibernateTemplate.execute(session -> session.createMutationQuery(hql)), hql);
        Throwable cause = thrown;
        while (cause != null && !(cause instanceof QueryException)) {
            cause = cause.getCause();
        }
        assertInstanceOf(QueryException.class, cause, "expected a QueryException for: " + hql);
    }

    @Test
    void updateWithoutFromIsAccepted() {
        assertDoesNotThrow(() -> hibernateTemplate.execute(session -> session.createMutationQuery(
            "update Employee e set e.name = :n where e.id = :id")));
    }

    private void assertRejected(String hql) {
        RuntimeException thrown = assertThrows(RuntimeException.class,
            () -> hibernateTemplate.execute(session -> session.createQuery(hql).list()), hql);
        Throwable cause = thrown;
        while (cause != null && !(cause instanceof SemanticException)) {
            cause = cause.getCause();
        }
        assertInstanceOf(SemanticException.class, cause, "expected a SemanticException for: " + hql);
    }
}
