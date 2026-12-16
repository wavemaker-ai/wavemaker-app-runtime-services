/*******************************************************************************
 * Copyright (C) 2025-2026 WaveMaker, Inc. All Rights Reserved.
 *
 * This software is the confidential and proprietary information of WaveMaker, Inc.
 * You shall not disclose such Confidential Information and shall use it only in accordance with the
 * terms of the source code license agreement you entered into with WaveMaker, Inc.
 ******************************************************************************/
package com.wavemaker.runtime.data.dao.util;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HqlRewriterTest {

    private static final Map<String, String> KINDS = Map.of("Rec.id", "integer", "Rec.day", "date", "Rec.stamp", "timestamp",
        "Rec.amount", "decimal", "Rec.text", "string", "Rec.flag", "boolean", "Rec.code", "string", "Emp.id", "integer", "Emp.code", "integer");

    private static final HqlRewriter.EntityTypes MODEL = new HqlRewriter.EntityTypes() {
        @Override
        public String typeOf(String entity, String attribute) {
            return KINDS.get(entity + "." + attribute);
        }

        @Override
        public String targetOf(String entity, String attribute) {
            return switch (entity + "." + attribute) {
                case "Emp.dept" -> "Rec";
                case "Emp.team" -> "Team";
                default -> null;
            };
        }

        @Override
        public String idOf(String entity) {
            // Team has a composite id
            return switch (entity) {
                case "Rec", "Emp" -> "id";
                default -> null;
            };
        }
    };

    private String rewritten(String hql) {
        return HqlRewriter.rewrite(hql, MODEL).hql();
    }

    @Test
    void aNumberWrittenAsAStringIsWrittenAsANumber() {
        assertEquals("from Rec r where r.id = 1", rewritten("from Rec r where r.id = '1'"));
        assertEquals("from Rec r where r.amount > 12.5", rewritten("from Rec r where r.amount > '12.5'"));
        assertEquals("from Rec r where r.id in (1, 2)", rewritten("from Rec r where r.id in ('1', '2')"));
    }

    @Test
    void aDateAndATimestampWrittenAsAStringAreWrittenInTheirType() {
        assertEquals("from Rec r where r.day = {d '2024-01-15'}", rewritten("from Rec r where r.day = '2024-01-15'"));
        assertEquals("from Rec r where r.stamp >= {ts '2024-01-15 10:30:00'}", rewritten("from Rec r where r.stamp >= '2024-01-15T10:30'"));
        assertEquals("from Rec r where r.day between {d '2024-01-01'} and {d '2024-12-31'}",
            rewritten("from Rec r where r.day between '2024-01-01' and '2024-12-31'"));
        assertEquals("from Rec r where {d '2024-01-15'} < r.day", rewritten("from Rec r where '2024-01-15' < r.day"));
    }

    @Test
    void aStringAttributeKeepsItsLiteral() {
        String hql = "from Rec r where r.text = '10106' and r.text = '2024-01-15'";
        assertEquals(hql, rewritten(hql));
    }

    @Test
    void aBooleanAttributeComparedWithAStringIsWrittenAsTrueOrFalse() {
        assertEquals("from Rec r where r.flag = true", rewritten("from Rec r where r.flag = 'Y'"));
        assertEquals("from Rec r where r.flag <> false", rewritten("from Rec r where r.flag <> 'no'"));
        assertEquals("from Rec r where r.flag = true or r.flag = false", rewritten("from Rec r where r.flag = 'TRUE' or r.flag = '0'"));
        assertEquals("from Rec r where r.flag in (true, false)", rewritten("from Rec r where r.flag in ('t', 'F')"));
    }

    @Test
    void aBooleanAttributeComparedWithAStringOfAnotherMeaningIsLeftAlone() {
        String hql = "from Rec r where r.flag = 'maybe'";
        assertFalse(HqlRewriter.rewrite(hql, MODEL).changed());
    }

    @Test
    void aLiteralOfAnUnknownAttributeIsLeftAlone() {
        String hql = "from Rec r where r.missing = '1'";
        assertEquals(hql, rewritten(hql));
    }

    @Test
    void aLiteralInTheJdbcFormIsNotRewrittenAgain() {
        String hql = "from Rec r where r.day = {d '2024-01-15'}";
        assertEquals(hql, rewritten(hql));
    }

    @Test
    void theAliasOfAJoinGivesTheTypeOfItsEntity() {
        assertEquals("select e, r from Emp e join e.dept r where r.id = 3", rewritten("from Emp e join e.dept r where r.id = '3'"));
    }

    @Test
    void aComparisonWithNullBecomesIsNull() {
        assertEquals("from Rec r where r.day is null and r.id is not null", rewritten("from Rec r where r.day = null and r.id <> null"));
        assertEquals("from Rec r where r.day is null", rewritten("from Rec r where r.day=null"));
    }

    @Test
    void theNullOfTheSetClauseOfAnUpdateIsAnAssignment() {
        assertEquals("update Rec r set r.day = null where r.id is null", rewritten("update Rec r set r.day = null where r.id = null"));
    }

    @Test
    void severalRootsWithoutASelectGetOne() {
        assertEquals("select r, e from Rec r, Emp e where r.id = e.id", rewritten("from Rec r, Emp e where r.id = e.id"));
        assertEquals("select e, r from Emp e join e.dept r", rewritten("from Emp e join e.dept r"));
    }

    @Test
    void oneRootOrAnExplicitSelectIsNotChanged() {
        assertFalse(HqlRewriter.rewrite("from Rec r where r.id = 1", MODEL).changed());
        assertFalse(HqlRewriter.rewrite("select r from Rec r, Emp e", MODEL).changed());
        assertFalse(HqlRewriter.rewrite("from Rec r join fetch r.parts", MODEL).changed());
    }

    @Test
    void aKeywordInsideAStringLiteralIsNotPartOfTheQuery() {
        String hql = "from Rec r where r.text = 'a, b where c = null'";
        assertEquals(hql, rewritten(hql));
    }

    @Test
    void theChangesAreNamed() {
        assertTrue(HqlRewriter.rewrite("from Rec r where r.id = '1'", MODEL).changes().get(0).contains("r.id"));
    }

    // ---------------------------------------------------------------- an association compared with a number

    @Test
    void anAssociationComparedWithANumberComparesItsId() {
        assertEquals("from Emp e where e.dept.id = 1", rewritten("from Emp e where e.dept = 1"));
        assertEquals("from Emp e where e.dept.id <> 1", rewritten("from Emp e where e.dept <> 1"));
        assertEquals("from Emp e where 1 = e.dept.id", rewritten("from Emp e where 1 = e.dept"));
        assertEquals("from Emp e where e.dept.id in (1, 2)", rewritten("from Emp e where e.dept in (1, 2)"));
        assertEquals("from Emp where dept.id = 1", rewritten("from Emp where dept = 1"));
        assertEquals("update Emp e set e.code = 2 where e.dept.id = 1", rewritten("update Emp e set e.code = 2 where e.dept = 1"));
        assertEquals("from Emp e where e.id in (select x.id from Emp x where x.dept.id = 1)",
            rewritten("from Emp e where e.id in (select x.id from Emp x where x.dept = 1)"));
    }

    @Test
    void anAssociationComparedWithANumberIsNamedInTheChanges() {
        assertTrue(HqlRewriter.rewrite("from Emp e where e.dept = 1", MODEL).changes().get(0).contains("e.dept.id"));
    }

    @Test
    void anAttributeAnAssociationWithoutASingleIdOrAParameterIsNotChanged() {
        for (String hql : new String[]{"from Emp e where e.code = 1", "from Emp e where e.dept.id = 1", "from Emp e where e.team = 1",
            "from Emp e where e.dept = :dept", "from Emp e where e.dept = ?1", "from Emp e where e.unknown = 1",
            "from Emp e where substring(e.code, 1, 2) = :c"}) {
            assertFalse(HqlRewriter.rewrite(hql, MODEL).changed(), hql);
        }
    }

    // ---------------------------------------------------------------- update from

    @Test
    void theFromOfAnUpdateIsRemoved() {
        assertEquals("update Emp e set e.code = 2 where e.id = :id", rewritten("update from Emp e set e.code = 2 where e.id = :id"));
        assertEquals("UPDATE Emp set code = 2", rewritten("UPDATE FROM Emp set code = 2"));
        assertEquals("update Rec r set r.flag = true where r.id is null", rewritten("update from Rec r set r.flag = 'Y' where r.id = null"));
    }

    @Test
    void anUpdateWithoutFromAndADeleteFromAreNotChanged() {
        assertFalse(HqlRewriter.rewrite("update Emp e set e.code = 2", MODEL).changed());
        assertFalse(HqlRewriter.rewrite("delete from Emp e where e.id = :id", MODEL).changed());
        assertFalse(HqlRewriter.rewrite("update Emp e set e.text = 'update from'", MODEL).changed());
    }

    // ---------------------------------------------------------------- what a literal is compared with

    @Test
    void anAttributeAlongAnAssociationGetsItsType() {
        assertEquals("from Emp e where e.dept.id = 3", rewritten("from Emp e where e.dept.id = '3'"));
        assertEquals("from Emp e where e.dept.day >= {d '2024-01-15'}", rewritten("from Emp e where e.dept.day >= '2024-01-15'"));
    }

    @Test
    void anAttributeWithoutAnAliasOfTheSingleRootGetsItsType() {
        assertEquals("from Rec where id = 1", rewritten("from Rec where id = '1'"));
        assertEquals("from Rec r where day = {d '2024-01-15'}", rewritten("from Rec r where day = '2024-01-15'"));
        assertEquals("from Emp where dept.id = 3", rewritten("from Emp where dept.id = '3'"));
        assertEquals("update Rec set flag = true where id = 1", rewritten("update Rec set flag = 'Y' where id = '1'"));
    }

    @Test
    void anAttributeWithoutAnAliasIsLeftWhenTheQueryHasAJoinOrSeveralRoots() {
        assertTrue(rewritten("from Emp e join e.dept r where id = '1'").endsWith("id = '1'"));
        assertTrue(rewritten("from Rec r, Emp e where id = '1'").endsWith("id = '1'"));
    }

    @Test
    void aFunctionOfAnAttributeGetsTheTypeItReturns() {
        assertEquals("from Rec r where year(r.day) = 2024", rewritten("from Rec r where year(r.day) = '2024'"));
        assertEquals("from Rec r where 2024 = year(r.day)", rewritten("from Rec r where '2024' = year(r.day)"));
        assertEquals("select r.flag from Rec r group by r.flag having count(r) > 1",
            rewritten("select r.flag from Rec r group by r.flag having count(r) > '1'"));
        assertEquals("select r.flag from Rec r group by r.flag having max(r.day) < {d '2024-01-15'}",
            rewritten("select r.flag from Rec r group by r.flag having max(r.day) < '2024-01-15'"));
        assertEquals("select r.flag from Rec r group by r.flag having avg(r.amount) > 1.5",
            rewritten("select r.flag from Rec r group by r.flag having avg(r.amount) > '1.5'"));
        for (String hql : new String[]{"from Rec r where upper(r.text) = '1'", "from Rec r where coalesce(r.id, 0) = '1'",
            "from Rec r where (select max(x.id) from Rec x) = '1'"}) {
            assertEquals(hql, rewritten(hql));
        }
    }

    @Test
    void aNegativeNumberANumberWithSpacesAndADateAtMidnightAreRewritten() {
        assertEquals("from Rec r where r.id = -1", rewritten("from Rec r where r.id = '-1'"));
        assertEquals("from Rec r where r.amount > 12.5", rewritten("from Rec r where r.amount > ' 12.5 '"));
        assertEquals("from Rec r where r.day = {d '2024-01-15'}", rewritten("from Rec r where r.day = '2024-01-15 00:00:00'"));
        String withTime = "from Rec r where r.day = '2024-01-15 10:30:00'";
        assertEquals(withTime, rewritten(withTime), "a date with a time that is not midnight is not one day");
    }

    @Test
    void parametersAreNotWhatALiteralIsComparedWith() {
        String hql = "from Rec r where :id = '1' and r.id = :id";
        assertEquals(hql, rewritten(hql));
    }

    // ---------------------------------------------------------------- between and in

    @Test
    void notInNotBetweenAndABetweenWithAParameterAreRewritten() {
        assertEquals("from Rec r where r.id not in (1, 2)", rewritten("from Rec r where r.id not in ('1', '2')"));
        assertEquals("from Rec r where r.day not between {d '2024-01-01'} and {d '2024-12-31'}",
            rewritten("from Rec r where r.day not between '2024-01-01' and '2024-12-31'"));
        assertEquals("from Rec r where r.day between :from and {d '2024-12-31'}", rewritten("from Rec r where r.day between :from and '2024-12-31'"));
        assertEquals("from Rec r where r.day in ({d '2024-01-15'}, {d '2024-02-01'})",
            rewritten("from Rec r where r.day in ({d '2024-01-15'}, '2024-02-01')"));
    }

    @Test
    void theLiteralsOfASubqueryOfAnInAreNotTakenForAList() {
        String hql = "from Rec r where r.id in (select x.id from Rec x where x.text like '5')";
        assertEquals(hql, rewritten(hql));
    }

    @Test
    void aLongListOfValuesBeforeALiteralIsRead() {
        String values = "'a', ".repeat(4999) + "'a'";
        assertEquals("from Rec r where r.code in (" + values + ") and r.id = 5",
            rewritten("from Rec r where r.code in (" + values + ") and r.id = '5'"));
    }

    // ---------------------------------------------------------------- subqueries

    @Test
    void aSubqueryAliasThatHidesOneOfTheQueryHasTheTypeOfItsOwnEntity() {
        String hql = "from Emp e where e.id in (select e.id from Rec e where e.code = '5')";
        assertEquals(hql, rewritten(hql), "Rec.code is a string, Emp.code is not");
        assertEquals("from Rec e where e.id in (select e.id from Emp e where e.code = 5)",
            rewritten("from Rec e where e.id in (select e.id from Emp e where e.code = '5')"));
    }

    @Test
    void aLiteralOfASubqueryGetsTheTypeOfItsOwnAliasesAndOfTheQueryAroundIt() {
        assertEquals("from Emp e where e.id in (select r.id from Rec r where r.id = 5)",
            rewritten("from Emp e where e.id in (select r.id from Rec r where r.id = '5')"));
        assertEquals("from Emp e where exists (select r.id from Rec r where r.id = e.id and e.code = 5)",
            rewritten("from Emp e where exists (select r.id from Rec r where r.id = e.id and e.code = '5')"));
    }

    @Test
    void aJoinOfASubqueryInAJoinConditionIsNotSelected() {
        assertEquals("select e, d from Emp e join e.dept d on d.id in (select y.id from Emp x join x.dept y)",
            rewritten("from Emp e join e.dept d on d.id in (select y.id from Emp x join x.dept y)"));
    }

    @Test
    void aDeleteWithOrWithoutFromHasItsAlias() {
        assertEquals("delete Rec r where r.id = 1", rewritten("delete Rec r where r.id = '1'"));
        assertEquals("delete from Rec r where r.id = 1", rewritten("delete from Rec r where r.id = '1'"));
    }

    @Test
    void aQueryRunForTheRowsOfOneEntityGetsNoSelectClause() {
        assertEquals("from Emp e join e.dept d where e.id = 1",
            HqlRewriter.rewrite("from Emp e join e.dept d where e.id = '1'", MODEL, false).hql());
    }

    @Test
    void theChangesAreInTheOrderOfTheQuery() {
        List<String> changes = HqlRewriter.rewrite("from Rec r where r.day = null and r.id = '1' and r.flag = 'Y'", MODEL).changes();
        assertEquals(3, changes.size(), changes.toString());
        assertTrue(changes.get(0).contains("null"));
        assertTrue(changes.get(1).contains("r.id"));
        assertTrue(changes.get(2).contains("r.flag"));
    }
}
