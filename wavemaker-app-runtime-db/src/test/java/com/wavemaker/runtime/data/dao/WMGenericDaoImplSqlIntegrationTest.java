/*******************************************************************************
 * Copyright (C) 2025-2026 WaveMaker, Inc. All Rights Reserved.
 *
 * This software is the confidential and proprietary information of WaveMaker, Inc.
 * You shall not disclose such Confidential Information and shall use it only in accordance with the
 * terms of the source code license agreement you entered into with WaveMaker, Inc.
 ******************************************************************************/
package com.wavemaker.runtime.data.dao;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;

import com.wavemaker.runtime.commons.file.model.ExportType;
import com.wavemaker.runtime.data.exception.EntityNotFoundException;
import com.wavemaker.runtime.data.export.DataExportOptions;
import com.wavemaker.runtime.data.expression.AttributeType;
import com.wavemaker.runtime.data.expression.QueryFilter;
import com.wavemaker.runtime.data.expression.Type;
import com.wavemaker.runtime.data.model.Aggregation;
import com.wavemaker.runtime.data.model.AggregationInfo;
import com.wavemaker.runtime.data.model.AggregationType;
import com.wavemaker.runtime.data.support.AbstractHibernateIntegrationTest;
import com.wavemaker.runtime.data.support.TestHrdbDepartmentDao;
import com.wavemaker.runtime.data.support.entity.HrdbDepartment;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The SQL that each {@link WMGenericDaoImpl} method sends for an entity shaped like the ones Studio generates, called
 * the way the generated ServiceImpl (wavemaker-studio-app-db-impl, templates/data/service_impl.ftl) calls it: create
 * then refresh, update then refresh, findById then delete, and so on. The SQL is captured by the base class's
 * SqlRecorder.
 *
 * <p>These pin what must stay the same when Hibernate is upgraded - which statements run, against which table and
 * columns, with what condition, and with every value as a bind parameter - and deliberately not the exact SQL text:
 * aliases, spacing, quoting, column order and the paging syntax are Hibernate's own and are expected to change between
 * versions. Each test also checks the data, since the right SQL with the wrong values is still wrong.
 *
 * <p>Methods only a related entity's service uses (getAssociatedObjects, findAllChildren, findRemainingChildren) are
 * not covered here: HrdbDepartment has no relations.
 */
class WMGenericDaoImplSqlIntegrationTest extends AbstractHibernateIntegrationTest {

    private static final Set<String> NON_ID_COLUMNS =
        Set.of("name", "budget", "q1", "q2", "q3", "q4", "dept_code", "location", "tenant_id");

    // Postgres schema-qualifies the table (hibernate.default_schema); HSQLDB does not.
    private static final String TABLE = "([a-z0-9_]+\\.)?hrdb_department";

    // An optional table alias, e.g. "hrdbdepart0_" or "this_" (Hibernate 5), "hd1_0" (Hibernate 6+).
    private static final String ALIAS = "[a-z0-9_]*";

    // "select <anything> from HRDB_DEPARTMENT <alias>", in compact form.
    private static final String SELECT_FROM_TABLE = "select.*from" + TABLE + ALIAS;

    private TestHrdbDepartmentDao dao;

    @BeforeEach
    void createDao() {
        dao = new TestHrdbDepartmentDao(hibernateTemplate);
    }

    private static HrdbDepartment engineering() {
        return department("Engineering", "ENG", 500000, "Hyderabad");
    }

    private static HrdbDepartment department(String name, String deptCode, int budget, String location) {
        HrdbDepartment department = new HrdbDepartment();
        department.setName(name);
        department.setBudget(budget);
        department.setDeptCode(deptCode);
        department.setLocation(location);
        return department;
    }

    /** Three departments, saved and cleared from the session so every later read goes to the database. */
    private List<HrdbDepartment> threeDepartments() {
        List<HrdbDepartment> departments = List.of(
            dao.create(department("Engineering", "ENG", 500000, "Hyderabad")),
            dao.create(department("Sales", "SAL", 200000, "Hyderabad")),
            dao.create(department("Operations", "OPS", 300000, "Pune")));
        flushAndClear();
        return departments;
    }

    private List<String> sqlOf(Runnable action) {
        sqlRecorder.clear();
        action.run();
        return sqlRecorder.statements();
    }

    /**
     * Lower case, without quote characters (MySQL's backticks too), with runs of whitespace collapsed - Hibernate's
     * spacing varies.
     */
    private static String normalized(String sql) {
        return sql.toLowerCase().replace("\"", "").replace("`", "").replaceAll("\\s+", " ").trim();
    }

    /**
     * {@link #normalized} with every space removed too: WMHSQLDialect "quotes" names with spaces, e.g.
     * "hrdbdepart0_. DEPT_ID =?", so only the compact form reads the same on HSQLDB, Postgres and MySQL.
     */
    private static String compact(String sql) {
        return normalized(sql).replace(" ", "");
    }

    private static void assertMatches(String compactRegex, String sql) {
        assertTrue(compact(sql).matches(compactRegex), "expected " + compactRegex + " but was:\n" + sql);
    }

    private static List<String> insertColumns(String insert) {
        String sql = normalized(insert);
        return splitList(sql.substring(sql.indexOf('(') + 1, sql.indexOf(')')));
    }

    private static List<String> insertValues(String insert) {
        String sql = normalized(insert);
        String values = sql.substring(sql.indexOf(" values ") + " values ".length());
        return splitList(values.substring(values.indexOf('(') + 1, values.lastIndexOf(')')));
    }

    /** The columns an UPDATE sets, each of which must be set to a bind parameter. */
    private static List<String> updatedColumns(String update) {
        String sql = compact(update);
        String assignments = sql.substring(sql.indexOf("set") + "set".length(), sql.indexOf("where"));
        return splitList(assignments).stream()
            .peek(assignment -> assertTrue(assignment.endsWith("=?"), update))
            .map(assignment -> assignment.substring(0, assignment.indexOf('=')))
            .toList();
    }

    private static List<String> splitList(String commaSeparated) {
        return Arrays.stream(commaSeparated.split(",")).map(String::trim).toList();
    }

    private static List<String> names(List<HrdbDepartment> departments) {
        return departments.stream().map(department -> department == null ? null : department.getName()).toList();
    }

    // ---- create (ServiceImpl.create: wmGenericDao.create, then wmGenericDao.refresh) ----

    @Test
    void createSendsExactlyOneInsertIntoTheEntitysTable() {
        List<String> sql = sqlOf(() -> dao.create(engineering()));

        assertEquals(1, sql.size(), String.join("\n", sql));
        assertTrue(normalized(sql.get(0)).matches("insert into " + TABLE + " \\(.*"), sql.get(0));
    }

    @Test
    void theIdIsGeneratedByTheDatabaseNotSentFromJava() {
        HrdbDepartment department = engineering();

        String insert = sqlOf(() -> dao.create(department)).get(0);

        // One bind parameter per non-id column: no id value is bound from Java.
        assertEquals(NON_ID_COLUMNS.size(), insertValues(insert).stream().filter("?"::equals).count(), insert);
        // HSQLDB lists the id column with the keyword "default"; a dialect may instead leave it out.
        List<String> columns = insertColumns(insert);
        int idIndex = columns.indexOf("dept_id");
        if (idIndex >= 0) {
            assertEquals("default", insertValues(insert).get(idIndex), insert);
        }
        assertNotNull(department.getDeptId(), "the database-generated id is set on the object");
        flushAndClear();
        assertEquals("Engineering", hibernateTemplate.get(HrdbDepartment.class, department.getDeptId()).getName());
    }

    @Test
    void everyMappedColumnIsInTheInsertIncludingTheOnesLeftEmpty() {
        // q1-q4 and tenantId are never set.
        String insert = sqlOf(() -> dao.create(engineering())).get(0);

        assertTrue(insertColumns(insert).containsAll(NON_ID_COLUMNS), insert);
    }

    @Test
    void theValuesAreSentAsBindParametersNotWrittenIntoTheSql() {
        HrdbDepartment department = engineering();
        department.setName("O'Brien'); drop table HRDB_DEPARTMENT; --");

        String insert = sqlOf(() -> dao.create(department)).get(0);

        String sql = normalized(insert);
        assertFalse(sql.contains("o'brien"), insert);
        assertFalse(sql.contains("drop table"), insert);
        assertFalse(sql.contains("hyderabad"), insert);
        assertFalse(sql.contains("500000"), insert);
        flushAndClear();
        assertEquals("O'Brien'); drop table HRDB_DEPARTMENT; --",
            hibernateTemplate.get(HrdbDepartment.class, department.getDeptId()).getName());
    }

    @Test
    void fieldsLeftEmptyAreStoredAsNull() {
        HrdbDepartment department = dao.create(engineering());
        flushAndClear();

        HrdbDepartment stored = hibernateTemplate.get(HrdbDepartment.class, department.getDeptId());
        assertEquals(500000, stored.getBudget());
        assertEquals("ENG", stored.getDeptCode());
        assertNull(stored.getQ1());
        assertNull(stored.getQ2());
        assertNull(stored.getQ3());
        assertNull(stored.getQ4());
        assertNull(stored.getTenantId());
    }

    @Test
    void createThenRefreshAsTheGeneratedServiceDoesSendsOneInsertThenOneSelectById() {
        List<String> sql = sqlOf(() -> dao.refresh(dao.create(engineering())));

        assertEquals(2, sql.size(), String.join("\n", sql));
        assertTrue(normalized(sql.get(0)).startsWith("insert into"), sql.get(0));
        assertMatches(SELECT_FROM_TABLE + "where[a-z0-9_]+\\.dept_id=\\?", sql.get(1));
    }

    // ---- refresh ----

    @Test
    void refreshSendsOneSelectByIdFromTheEntitysTable() {
        HrdbDepartment department = dao.create(engineering());

        List<String> sql = sqlOf(() -> dao.refresh(department));

        assertEquals(1, sql.size(), String.join("\n", sql));
        assertMatches(SELECT_FROM_TABLE + "where[a-z0-9_]+\\.dept_id=\\?", sql.get(0));
    }

    @Test
    void refreshOverwritesTheObjectWithWhatTheDatabaseHolds() {
        HrdbDepartment department = dao.create(engineering());
        // Change the row behind the object's back, as a database default or trigger would.
        hibernateTemplate.execute(session -> session
            .createQuery("update HrdbDepartment set budget = 999, q1 = 7 where deptId = :id")
            .setParameter("id", department.getDeptId())
            .executeUpdate());
        assertEquals(500000, department.getBudget(), "the object still holds the value it was created with");

        HrdbDepartment refreshed = dao.refresh(department);

        assertEquals(999, refreshed.getBudget());
        assertEquals(7, refreshed.getQ1());
        assertEquals("Engineering", refreshed.getName());
    }

    // ---- getById / findById (ServiceImpl.getById, findById) ----

    @Test
    void findByIdSendsOneSelectByIdAndReturnsThatRow() {
        HrdbDepartment sales = threeDepartments().get(1);

        HrdbDepartment[] found = new HrdbDepartment[1];
        List<String> sql = sqlOf(() -> found[0] = dao.findById(sales.getDeptId()));

        assertEquals(1, sql.size(), String.join("\n", sql));
        assertMatches(SELECT_FROM_TABLE + "where[a-z0-9_]+\\.dept_id=\\?", sql.get(0));
        assertEquals("Sales", found[0].getName());
        assertEquals("SAL", found[0].getDeptCode());
    }

    @Test
    void findByIdOfAnIdWithNoRowThrowsEntityNotFoundRatherThanReturningNull() {
        // The generated delete(id) checks "if (deleted == null)" after findById; that branch can never run, because
        // findById throws instead. The generated findById catches this exception and returns null itself.
        threeDepartments();

        assertThrows(EntityNotFoundException.class, () -> dao.findById(-1));
    }

    // ---- findByMultipleIds (ServiceImpl.findByMultipleIds) ----

    @Test
    void findByMultipleIdsSendsOneSelectWithAnInListOfTheNonNullIds() {
        List<HrdbDepartment> departments = threeDepartments();
        List<Integer> ids = Arrays.asList(departments.get(2).getDeptId(), null, departments.get(0).getDeptId());

        List<HrdbDepartment>[] found = new List[1];
        List<String> sql = sqlOf(() -> found[0] = dao.findByMultipleIds(ids, true));

        assertEquals(1, sql.size(), String.join("\n", sql));
        // The ids are bound, never written into the SQL: one placeholder each (Hibernate 5), or all of them as one
        // array where the dialect supports arrays (Hibernate 6+: "in (unnest(?))" on HSQLDB, "= any (?)" on Postgres).
        assertMatches(SELECT_FROM_TABLE + "where[a-z0-9_]+\\.dept_id(in\\(\\?,\\?\\)|in\\(unnest\\(\\?\\)\\)|=any\\(\\?\\))",
            sql.get(0));
        assertEquals(Arrays.asList("Operations", null, "Engineering"), names(found[0]));
    }

    // ---- getByDeptCode (ServiceImpl's unique-key method: wmGenericDao.findByUniqueKey) ----

    @Test
    void findByUniqueKeySendsOneSelectWhereTheUniqueColumnEqualsABindParameter() {
        threeDepartments();
        Map<String, Object> deptCodeMap = new HashMap<>();
        deptCodeMap.put("deptCode", "SAL");

        HrdbDepartment[] found = new HrdbDepartment[1];
        List<String> sql = sqlOf(() -> found[0] = dao.findByUniqueKey(deptCodeMap));

        assertEquals(1, sql.size(), String.join("\n", sql));
        assertMatches(SELECT_FROM_TABLE + "where[a-z0-9_]+\\.dept_code=\\?", sql.get(0));
        assertEquals("Sales", found[0].getName());
    }

    @Test
    void findByUniqueKeyWithNoMatchingRowThrowsEntityNotFound() {
        threeDepartments();

        assertThrows(EntityNotFoundException.class, () -> dao.findByUniqueKey(Map.of("deptCode", "NONE")));
    }

    // ---- update (ServiceImpl.update: wmGenericDao.update, then wmGenericDao.refresh) ----

    @Test
    void updateThenRefreshLoadsTheRowThenSendsOneUpdateOfEveryColumnByIdThenOneSelectById() {
        HrdbDepartment sales = threeDepartments().get(1);
        // As a REST request delivers it: a new, detached object carrying the id and every field.
        HrdbDepartment changed = department("Sales and Marketing", "SAL", 250000, "Hyderabad");
        changed.setDeptId(sales.getDeptId());

        List<String> sql = sqlOf(() -> {
            dao.update(changed);
            dao.refresh(changed);
        });

        // WMGenericDaoImpl.update merges the detached object: the row is loaded by id first, so the UPDATE carries
        // only what changed against it, then the service's refresh reads it back.
        assertEquals(3, sql.size(), String.join("\n", sql));
        assertMatches(SELECT_FROM_TABLE + "where[a-z0-9_]+\\.dept_id=\\?", sql.get(0));
        assertMatches("update" + TABLE + "set.*wheredept_id=\\?", sql.get(1));
        // Every column is set, not only the changed ones, and the id is only in the WHERE.
        assertEquals(NON_ID_COLUMNS, Set.copyOf(updatedColumns(sql.get(1))), sql.get(1));
        assertMatches(SELECT_FROM_TABLE + "where[a-z0-9_]+\\.dept_id=\\?", sql.get(2));
    }

    @Test
    void updateWritesTheNewValuesAndTheFieldsTheRequestLeftOutBecomeNull() {
        HrdbDepartment sales = threeDepartments().get(1);
        HrdbDepartment changed = new HrdbDepartment();
        changed.setDeptId(sales.getDeptId());
        changed.setName("Sales and Marketing");
        changed.setDeptCode("SAL");
        changed.setBudget(250000);
        // location is left out.

        String update = sqlOf(() -> dao.update(changed)).stream()
            .filter(statement -> normalized(statement).startsWith("update")).findFirst().orElseThrow();
        flushAndClear();

        assertFalse(normalized(update).contains("marketing"), update);
        HrdbDepartment stored = hibernateTemplate.get(HrdbDepartment.class, sales.getDeptId());
        assertEquals("Sales and Marketing", stored.getName());
        assertEquals(250000, stored.getBudget());
        assertNull(stored.getLocation(), "a full update writes every column, so a field left out becomes null");
    }

    // ---- delete (ServiceImpl.delete(id): wmGenericDao.findById, then wmGenericDao.delete) ----

    @Test
    void deleteByIdAsTheGeneratedServiceDoesSendsASelectByIdThenADeleteById() {
        HrdbDepartment sales = threeDepartments().get(1);

        List<String> sql = sqlOf(() -> {
            dao.delete(dao.findById(sales.getDeptId()));
            hibernateTemplate.flush();
        });

        assertEquals(2, sql.size(), String.join("\n", sql));
        assertMatches(SELECT_FROM_TABLE + "where[a-z0-9_]+\\.dept_id=\\?", sql.get(0));
        assertMatches("deletefrom" + TABLE + "wheredept_id=\\?", sql.get(1));
        flushAndClear();
        assertNull(hibernateTemplate.get(HrdbDepartment.class, sales.getDeptId()));
        assertEquals(2, dao.count());
    }

    @Test
    void deleteSendsNoSqlItselfTheDeleteIsSentWhenTheSessionFlushes() {
        // Unlike create and update, WMGenericDaoImpl.delete does not flush: in an app the DELETE goes out when the
        // service's transaction commits.
        HrdbDepartment sales = dao.findById(threeDepartments().get(1).getDeptId());

        assertEquals(List.of(), sqlOf(() -> dao.delete(sales)));

        List<String> atFlush = sqlOf(() -> hibernateTemplate.flush());
        assertEquals(1, atFlush.size(), String.join("\n", atFlush));
        assertMatches("deletefrom" + TABLE + "wheredept_id=\\?", atFlush.get(0));
    }

    // ---- findAll(QueryFilter[], Pageable) (ServiceImpl.findAll: wmGenericDao.search) ----

    @Test
    void searchSendsACountThenASelectBothFilteredByTheQueryFiltersAndTheSelectSorted() {
        threeDepartments();
        QueryFilter inHyderabad = new QueryFilter("location", "Hyderabad", Type.EQUALS, AttributeType.STRING);

        Page<HrdbDepartment>[] page = new Page[1];
        List<String> sql = sqlOf(() -> page[0] =
            dao.search(new QueryFilter[] {inHyderabad}, PageRequest.of(0, 1, Sort.by("name"))));

        assertEquals(2, sql.size(), String.join("\n", sql));
        assertMatches("selectcount\\([^)]*\\).*from" + TABLE + ALIAS + "where[a-z0-9_]+\\.location=\\?", sql.get(0));
        assertMatches(SELECT_FROM_TABLE + "where[a-z0-9_]+\\.location=\\?orderby[a-z0-9_]+\\.name(asc)?.*", sql.get(1));
        assertFalse(normalized(String.join(" ", sql)).contains("hyderabad"), "the filter value is a bind parameter");
        // Page size 1 against 2 matches, so the total can only be right if the count query is.
        assertEquals(2, page[0].getTotalElements());
        assertEquals(List.of("Engineering"), names(page[0].getContent()));
    }

    // ---- findAll(String, Pageable) (ServiceImpl.findAll: wmGenericDao.searchByQuery) ----

    @Test
    void searchByQuerySendsASelectThenACountBothCarryingTheWmqlCondition() {
        threeDepartments();

        Page<HrdbDepartment>[] page = new Page[1];
        List<String> sql = sqlOf(() -> page[0] =
            dao.searchByQuery("budget > 250000", PageRequest.of(0, 1, Sort.by("name"))));

        assertEquals(2, sql.size(), String.join("\n", sql));
        assertMatches(SELECT_FROM_TABLE + "where[a-z0-9_]+\\.budget>\\?orderby[a-z0-9_]+\\.name(asc)?.*", sql.get(0));
        assertMatches("selectcount\\([^)]*\\).*from" + TABLE + ALIAS + "where[a-z0-9_]+\\.budget>\\?", sql.get(1));
        assertEquals(2, page[0].getTotalElements());
        assertEquals(List.of("Engineering"), names(page[0].getContent()));
    }

    @Test
    void aStringLiteralInTheWmqlQueryIsSentAsABindParameterNotWrittenIntoTheSql() {
        threeDepartments();

        Page<HrdbDepartment>[] page = new Page[1];
        List<String> sql = sqlOf(() -> page[0] = dao.searchByQuery("deptCode = 'SAL'", PageRequest.of(0, 10)));

        for (String statement : sql) {
            assertFalse(normalized(statement).contains("'sal'"), statement);
            assertMatches(".*where[a-z0-9_]+\\.dept_code=\\?.*", statement);
        }
        assertEquals(List.of("Sales"), names(page[0].getContent()));
    }

    // ---- count(String) (ServiceImpl.count: wmGenericDao.count) ----

    @Test
    void countSendsOneCountQueryWithTheWmqlCondition() {
        threeDepartments();

        long[] count = new long[1];
        List<String> sql = sqlOf(() -> count[0] = dao.count("budget > 250000"));

        assertEquals(1, sql.size(), String.join("\n", sql));
        assertMatches("selectcount\\([^)]*\\).*from" + TABLE + ALIAS + "where[a-z0-9_]+\\.budget>\\?", sql.get(0));
        assertEquals(2, count[0]);
    }

    // ---- getAggregatedValues (ServiceImpl.getAggregatedValues) ----

    @Test
    void getAggregatedValuesSendsOneGroupedSelectAndNoCountQuery() {
        threeDepartments();
        AggregationInfo aggregationInfo = new AggregationInfo();
        aggregationInfo.setGroupByFields(List.of("location"));
        aggregationInfo.setAggregations(List.of(new Aggregation("budget", AggregationType.SUM, "totalBudget")));

        Page<Map<String, Object>>[] page = new Page[1];
        List<String> sql = sqlOf(() -> page[0] = dao.getAggregatedValues(aggregationInfo, PageRequest.of(0, 10)));

        // No count query: QueryHelper.getCountQuery builds none for a GROUP BY (the total is Integer.MAX_VALUE).
        assertEquals(1, sql.size(), String.join("\n", sql));
        assertMatches("select[a-z0-9_]+\\.location.*sum\\([a-z0-9_]+\\.budget\\).*from" + TABLE + ALIAS + "groupby.*",
            sql.get(0));
        Map<Object, Object> totalByLocation = new HashMap<>();
        page[0].getContent().forEach(row -> totalByLocation.put(row.get("location"), row.get("totalBudget")));
        assertEquals(Map.of("Hyderabad", 700000L, "Pune", 300000L), Map.of(
            "Hyderabad", ((Number) totalByLocation.get("Hyderabad")).longValue(),
            "Pune", ((Number) totalByLocation.get("Pune")).longValue()));
    }

    // ---- export (ServiceImpl.export; the Downloadable overload calls this one) ----

    @Test
    void exportSendsOneFilteredSortedSelectAndWritesItsRows() {
        threeDepartments();
        ByteArrayOutputStream outputStream = new ByteArrayOutputStream();

        List<String> sql = sqlOf(() -> dao.export(new DataExportOptions(ExportType.CSV, 10, "budget > 250000"),
            PageRequest.of(0, 10, Sort.by("name")), outputStream));

        // No count query: an export reads the rows once, through a scrollable result.
        assertEquals(1, sql.size(), String.join("\n", sql));
        assertMatches(SELECT_FROM_TABLE + "where[a-z0-9_]+\\.budget>\\?orderby[a-z0-9_]+\\.name(asc)?.*", sql.get(0));
        List<String> lines = outputStream.toString(StandardCharsets.UTF_8).lines()
            .filter(line -> !line.isBlank()).toList();
        assertEquals(3, lines.size(), String.join("\n", lines));
        assertTrue(lines.get(1).contains("Engineering"), lines.get(1));
        assertTrue(lines.get(2).contains("Operations"), lines.get(2));
    }
}
