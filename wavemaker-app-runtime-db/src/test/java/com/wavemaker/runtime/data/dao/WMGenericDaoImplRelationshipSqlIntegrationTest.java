/*******************************************************************************
 * Copyright (C) 2025-2026 WaveMaker, Inc. All Rights Reserved.
 *
 * This software is the confidential and proprietary information of WaveMaker, Inc.
 * You shall not disclose such Confidential Information and shall use it only in accordance with the
 * terms of the source code license agreement you entered into with WaveMaker, Inc.
 ******************************************************************************/
package com.wavemaker.runtime.data.dao;

import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;

import com.wavemaker.runtime.data.support.AbstractHibernateIntegrationTest;
import com.wavemaker.runtime.data.support.TestHrdbDepartmentDao;
import com.wavemaker.runtime.data.support.TestHrdbEmployeeDao;
import com.wavemaker.runtime.data.support.entity.HrdbDepartment;
import com.wavemaker.runtime.data.support.entity.HrdbEmployee;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The SQL {@link WMGenericDaoImpl} sends for a Studio-shaped many-to-one - HrdbEmployee to HrdbDepartment, with
 * cascade left off as Studio defaults it - called the way the generated services call it: the employee's create and
 * update, the department service's findAssociatedEmployees, and the DAO's other relation lookups
 * (getAssociatedObjects, and findAllChildren and findRemainingChildren, which a cascade-enabled service's delete and
 * update call). As in {@link WMGenericDaoImplSqlIntegrationTest}, which statements run and their tables, joins and
 * conditions are pinned, not the exact SQL text.
 */
class WMGenericDaoImplRelationshipSqlIntegrationTest extends AbstractHibernateIntegrationTest {

    // Postgres schema-qualifies names (hibernate.default_schema); HSQLDB does not.
    private static final String SCHEMA = "([a-z0-9_]+\\.)?";

    // An optional table alias, e.g. "hrdbemploy0_" or "this_" (Hibernate 5), "he1_0" (Hibernate 6+).
    private static final String ALIAS = "[a-z0-9_]*";

    private static final String FROM_EMPLOYEE = "from" + SCHEMA + "hrdb_employee" + ALIAS;

    private TestHrdbDepartmentDao departmentDao;
    private TestHrdbEmployeeDao employeeDao;
    private HrdbDepartment engineering;
    private HrdbDepartment sales;

    @BeforeEach
    void createDepartments() {
        departmentDao = new TestHrdbDepartmentDao(hibernateTemplate);
        employeeDao = new TestHrdbEmployeeDao(hibernateTemplate);
        engineering = departmentDao.create(department("Engineering", "ENG"));
        sales = departmentDao.create(department("Sales", "SAL"));
    }

    private static HrdbDepartment department(String name, String deptCode) {
        HrdbDepartment department = new HrdbDepartment();
        department.setName(name);
        department.setDeptCode(deptCode);
        return department;
    }

    private static HrdbEmployee employee(String firstName, HrdbDepartment department) {
        HrdbEmployee employee = new HrdbEmployee();
        employee.setFirstName(firstName);
        employee.setDepartment(department);
        return employee;
    }

    /** Ann and Bob in Engineering, Cid in Sales; saved and cleared from the session. */
    private List<HrdbEmployee> threeEmployees() {
        List<HrdbEmployee> employees = List.of(
            employeeDao.create(employee("Ann", engineering)),
            employeeDao.create(employee("Bob", engineering)),
            employeeDao.create(employee("Cid", sales)));
        flushAndClear();
        return employees;
    }

    private List<String> sqlOf(Runnable action) {
        sqlRecorder.clear();
        action.run();
        return sqlRecorder.statements();
    }

    /**
     * Lower case, without quote characters (MySQL's backticks too) or any whitespace: WMHSQLDialect "quotes" names
     * with spaces, e.g. "hrdbemploy0_. DEPT_ID =?", so only this form reads the same on HSQLDB, Postgres and MySQL.
     */
    private static String compact(String sql) {
        return sql.toLowerCase().replace("\"", "").replace("`", "").replaceAll("\\s+", "");
    }

    private static void assertMatches(String compactRegex, String sql) {
        assertTrue(compact(sql).matches(compactRegex), "expected " + compactRegex + " but was:\n" + sql);
    }

    private static List<String> firstNames(List<HrdbEmployee> employees) {
        return employees.stream().map(HrdbEmployee::getFirstName).sorted().toList();
    }

    // ---- create and update of the child (EmployeeServiceImpl.create, update) ----

    @Test
    void createWithADepartmentSetWritesTheDepartmentsIdIntoTheDeptIdColumnOnce() {
        HrdbEmployee ann = employee("Ann", engineering);

        List<String> sql = sqlOf(() -> employeeDao.create(ann));

        // One INSERT, into the employee table only: the department is not inserted or updated with it.
        assertEquals(1, sql.size(), String.join("\n", sql));
        String insert = compact(sql.get(0));
        assertTrue(insert.matches("insertinto" + SCHEMA + "hrdb_employee\\(.*"), sql.get(0));
        // DEPT_ID is mapped twice, but the many-to-one is read-only, so the column is written once.
        String columns = insert.substring(insert.indexOf('(') + 1, insert.indexOf(')'));
        assertEquals(1, List.of(columns.split(",")).stream().filter("dept_id"::equals).count(), sql.get(0));
        flushAndClear();
        assertEquals(engineering.getDeptId(), employeeDao.findById(ann.getEmpId()).getDeptId());
    }

    @Test
    void anEmployeeCreatedWithOnlyTheDeptIdSetIsLinkedToThatDepartment() {
        // A REST client usually sends just "deptId", not a nested department.
        HrdbEmployee dee = new HrdbEmployee();
        dee.setFirstName("Dee");
        dee.setDeptId(sales.getDeptId());

        employeeDao.create(dee);
        flushAndClear();

        assertEquals("Sales", employeeDao.findById(dee.getEmpId()).getDepartment().getName());
    }

    @Test
    void updateThatMovesAnEmployeeToAnotherDepartmentRewritesItsDeptIdColumn() {
        HrdbEmployee ann = threeEmployees().get(0);
        HrdbEmployee moved = new HrdbEmployee();
        moved.setEmpId(ann.getEmpId());
        moved.setFirstName("Ann");
        moved.setDeptId(sales.getDeptId());

        List<String> sql = sqlOf(() -> {
            employeeDao.update(moved);
            employeeDao.refresh(moved);
        });

        // update merges the detached object, loading the row by id first; then the UPDATE, then the refresh.
        assertEquals(3, sql.size(), String.join("\n", sql));
        assertMatches("select.*" + FROM_EMPLOYEE + "where[a-z0-9_]+\\.emp_id=\\?", sql.get(0));
        assertMatches("update" + SCHEMA + "hrdb_employeeset.*dept_id=\\?.*whereemp_id=\\?", sql.get(1));
        assertMatches("select.*" + FROM_EMPLOYEE + "where[a-z0-9_]+\\.emp_id=\\?", sql.get(2));
        flushAndClear();
        assertEquals("Sales", employeeDao.findById(ann.getEmpId()).getDepartment().getName());
    }

    // ---- reading the parent through the child ----

    @Test
    void theDepartmentIsNotJoinedWhenAnEmployeeIsReadButLoadedWithItsOwnSelectWhenFirstUsed() {
        HrdbEmployee ann = threeEmployees().get(0);

        HrdbEmployee[] found = new HrdbEmployee[1];
        List<String> findSql = sqlOf(() -> found[0] = employeeDao.findById(ann.getEmpId()));
        List<String> touchSql = sqlOf(() -> found[0].getDepartment().getName());

        assertEquals(1, findSql.size(), String.join("\n", findSql));
        assertMatches("select.*" + FROM_EMPLOYEE + "where[a-z0-9_]+\\.emp_id=\\?", findSql.get(0));
        assertFalse(compact(findSql.get(0)).contains("hrdb_department"), findSql.get(0));
        // fetch = LAZY: the department's own SELECT by id goes out only when it is first used.
        assertEquals(1, touchSql.size(), String.join("\n", touchSql));
        assertMatches("select.*from" + SCHEMA + "hrdb_department" + ALIAS + "where[a-z0-9_]+\\.dept_id=\\?",
            touchSql.get(0));
    }

    // ---- findAssociatedEmployees (DepartmentServiceImpl: EmployeeService.findAll("department.deptId = '<id>'")) ----

    @Test
    void theFindAssociatedEmployeesQueryFiltersOnTheEmployeesOwnDeptIdColumnWithoutAJoin() {
        threeEmployees();
        // Exactly the WMQL string the generated findAssociatedEmployees builds, the id quoted as a string.
        String query = "department.deptId = '" + engineering.getDeptId() + "'";

        Page<HrdbEmployee>[] page = new Page[1];
        List<String> sql = sqlOf(() -> page[0] = employeeDao.searchByQuery(query, PageRequest.of(0, 1, Sort.by("firstName"))));

        // The page, then a count, both reading DEPT_ID on the employee table: the department table is not joined.
        assertEquals(2, sql.size(), String.join("\n", sql));
        assertMatches("select.*" + FROM_EMPLOYEE + "where[a-z0-9_]+\\.dept_id=\\?orderby.*", sql.get(0));
        assertMatches("selectcount\\([^)]*\\).*" + FROM_EMPLOYEE + "where[a-z0-9_]+\\.dept_id=\\?", sql.get(1));
        sql.forEach(statement -> assertFalse(compact(statement).contains("join"), statement));
        // Page size 1 against 2 matches, so the total can only be right if the count query is.
        assertEquals(2, page[0].getTotalElements());
        assertEquals(List.of("Ann"), firstNames(page[0].getContent()));
    }

    // ---- getAssociatedObjects ----

    @Test
    void getAssociatedObjectsInnerJoinsTheDepartmentAndFiltersOnItsId() {
        threeEmployees();

        Page<HrdbEmployee>[] page = new Page[1];
        List<String> sql = sqlOf(() -> page[0] =
            employeeDao.getAssociatedObjects(engineering.getDeptId(), "department", "deptId", PageRequest.of(0, 1)));

        assertEquals(2, sql.size(), String.join("\n", sql));
        String join = FROM_EMPLOYEE + "(inner)?join" + SCHEMA + "hrdb_department" + ALIAS
            + "on[a-z0-9_]+\\.dept_id=[a-z0-9_]+\\.dept_idwhere[a-z0-9_]+\\.dept_id=\\?";
        assertMatches("selectcount\\([^)]*\\).*" + join, sql.get(0));
        assertMatches("select.*" + join + ".*", sql.get(1));
        assertEquals(2, page[0].getTotalElements());
    }

    // ---- findAllChildren, findRemainingChildren (a cascade-enabled service's delete and update) ----

    @Test
    void findAllChildrenSendsOneSelectOfTheEmployeesWhoseDeptIdIsTheParents() {
        threeEmployees();
        HrdbDepartment parent = departmentDao.findById(engineering.getDeptId());

        List<HrdbEmployee>[] children = new List[1];
        List<String> sql = sqlOf(() -> children[0] = employeeDao.findAllChildren(HrdbEmployee.class, "department", parent));

        assertEquals(1, sql.size(), String.join("\n", sql));
        assertMatches("select.*" + FROM_EMPLOYEE + "where[a-z0-9_]+\\.dept_id=\\?", sql.get(0));
        assertEquals(List.of("Ann", "Bob"), firstNames(children[0]));
    }

    @Test
    void findRemainingChildrenLeavesOutTheChildrenTheParentStillLists() {
        // The cascade-enabled update deletes whatever this returns: children no longer in the parent's list.
        List<HrdbEmployee> employees = threeEmployees();
        HrdbDepartment parent = departmentDao.findById(engineering.getDeptId());
        HrdbEmployee stillListed = employeeDao.findById(employees.get(0).getEmpId());

        List<HrdbEmployee>[] remaining = new List[1];
        List<String> sql = sqlOf(() -> remaining[0] =
            employeeDao.findRemainingChildren(HrdbEmployee.class, "department", parent, List.of(stillListed)));

        assertEquals(1, sql.size(), String.join("\n", sql));
        assertMatches("select.*" + FROM_EMPLOYEE + "where[a-z0-9_]+\\.dept_id=\\?and\\(?[a-z0-9_]+\\.emp_idnotin\\(\\?\\)\\)?",
            sql.get(0));
        assertEquals(List.of("Bob"), firstNames(remaining[0]));
    }

    // ---- deleting the parent (DepartmentServiceImpl.delete, cascade off) ----

    @Test
    void deletingADepartmentThatStillHasEmployeesIsRejectedByTheForeignKey() {
        threeEmployees();

        List<String> sql = sqlOf(() -> assertThrows(DataIntegrityViolationException.class, () -> {
            departmentDao.delete(departmentDao.findById(sales.getDeptId()));
            hibernateTemplate.flush();
        }));

        // With cascade off, nothing is done to the employees first: the DELETE is sent and the database refuses it.
        assertEquals(2, sql.size(), String.join("\n", sql));
        assertMatches("deletefrom" + SCHEMA + "hrdb_departmentwheredept_id=\\?", sql.get(1));
    }
}
