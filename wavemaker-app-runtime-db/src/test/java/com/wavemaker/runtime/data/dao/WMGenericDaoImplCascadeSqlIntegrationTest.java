/*******************************************************************************
 * Copyright (C) 2025-2026 WaveMaker, Inc. All Rights Reserved.
 *
 * This software is the confidential and proprietary information of WaveMaker, Inc.
 * You shall not disclose such Confidential Information and shall use it only in accordance with the
 * terms of the source code license agreement you entered into with WaveMaker, Inc.
 ******************************************************************************/
package com.wavemaker.runtime.data.dao;

import java.util.ArrayList;
import java.util.List;

import jakarta.persistence.Persistence;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import com.wavemaker.runtime.data.support.AbstractHibernateIntegrationTest;
import com.wavemaker.runtime.data.support.TestHrdbCascadeDepartmentDao;
import com.wavemaker.runtime.data.support.TestHrdbCascadeEmployeeDao;
import com.wavemaker.runtime.data.support.TestHrdbDepartmentDao;
import com.wavemaker.runtime.data.support.TestHrdbEmployeeDao;
import com.wavemaker.runtime.data.support.entity.HrdbCascadeDepartment;
import com.wavemaker.runtime.data.support.entity.HrdbCascadeEmployee;
import com.wavemaker.runtime.data.support.entity.HrdbDepartment;
import com.wavemaker.runtime.data.support.entity.HrdbEmployee;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The SQL {@link WMGenericDaoImpl} sends for a Studio app with cascade enabled, driven the way the generated
 * DepartmentServiceImpl drives it (wavemaker-studio-app-db-impl, templates/data/service_impl.ftl): create (the entity's
 * @PostPersist points the new employees at the department), update (cascade replace: employees no longer in the list
 * are found with findRemainingChildren and deleted) and delete, for the cascade remove options REMOVE (the
 * relation cascades it) and DETACH (delete(entity) first unlinks every employee with findAllChildren and an update).
 *
 * <p>The service bodies are copied into {@link #createAsTheServiceDoes}, {@link #updateAsTheServiceDoes} and
 * {@link #deleteDetachingTheEmployeesAsTheServiceDoes}. As in {@link WMGenericDaoImplSqlIntegrationTest}, the
 * statements and their tables and conditions are pinned, not the exact SQL text.
 */
class WMGenericDaoImplCascadeSqlIntegrationTest extends AbstractHibernateIntegrationTest {

    // Postgres schema-qualifies names (hibernate.default_schema); HSQLDB does not.
    private static final String SCHEMA = "([a-z0-9_]+\\.)?";

    // An optional table alias, e.g. "hrdbcascad0_" or "employees0_" (Hibernate 5).
    private static final String ALIAS = "[a-z0-9_]*";

    private TestHrdbCascadeDepartmentDao departmentDao;
    private TestHrdbCascadeEmployeeDao employeeDao;

    @BeforeEach
    void createDaos() {
        departmentDao = new TestHrdbCascadeDepartmentDao(hibernateTemplate);
        employeeDao = new TestHrdbCascadeEmployeeDao(hibernateTemplate);
    }

    private static HrdbCascadeEmployee employee(String firstName) {
        HrdbCascadeEmployee employee = new HrdbCascadeEmployee();
        employee.setFirstName(firstName);
        return employee;
    }

    private static HrdbCascadeDepartment engineeringWith(HrdbCascadeEmployee... employees) {
        HrdbCascadeDepartment department = new HrdbCascadeDepartment();
        department.setName("Engineering");
        department.setEmployees(new ArrayList<>(List.of(employees)));
        return department;
    }

    /** DepartmentServiceImpl.create: an IDENTITY id, so no related properties are set first. */
    private HrdbCascadeDepartment createAsTheServiceDoes(HrdbCascadeDepartment department) {
        HrdbCascadeDepartment departmentCreated = departmentDao.create(department);
        return departmentDao.refresh(departmentCreated);
    }

    /** DepartmentServiceImpl.update, with cascade replace on; employeeService.delete is the employee DAO's delete. */
    private HrdbCascadeDepartment updateAsTheServiceDoes(HrdbCascadeDepartment department) {
        List<HrdbCascadeEmployee> employees = department.getEmployees();
        if (employees != null && Persistence.getPersistenceUtil().isLoaded(employees)) {
            employees.forEach(_employee -> _employee.setDepartment(department));
        }

        departmentDao.update(department);
        departmentDao.refresh(department);

        // Deleting children which are not present in the list.
        if (employees != null && Persistence.getPersistenceUtil().isLoaded(employees) && !employees.isEmpty()) {
            List<HrdbCascadeEmployee> _remainingChildren = departmentDao.findRemainingChildren(
                HrdbCascadeEmployee.class, "department", department, employees);
            _remainingChildren.forEach(employeeDao::delete);
            department.setEmployees(employees);
        }
        return department;
    }

    /**
     * DepartmentServiceImpl.delete(Department) with cascade remove DETACH. DETACH adds no cascade to the relation, so
     * this runs on the cascade-off pair; employeeService.update is the employee DAO's update and refresh.
     */
    private void deleteDetachingTheEmployeesAsTheServiceDoes(TestHrdbDepartmentDao hrdbDepartmentDao,
                                                             TestHrdbEmployeeDao hrdbEmployeeDao,
                                                             HrdbDepartment department) {
        List<HrdbEmployee> employees = hrdbDepartmentDao.findAllChildren(HrdbEmployee.class, "department", department);
        for (HrdbEmployee _employee : employees) {
            _employee.setDepartment(null);
            hrdbEmployeeDao.update(_employee);
            hrdbEmployeeDao.refresh(_employee);
        }
        hrdbDepartmentDao.delete(department);
    }

    private List<String> sqlOf(Runnable action) {
        sqlRecorder.clear();
        action.run();
        return sqlRecorder.statements();
    }

    /**
     * Lower case, without quote characters (MySQL's backticks too) or any whitespace: WMHSQLDialect "quotes" names
     * with spaces, e.g. "insert into  HRDB_CASCADE_EMPLOYEE  ( EMP_ID , ...", so only this form reads the same on
     * HSQLDB, Postgres and MySQL.
     */
    private static String compact(String sql) {
        return sql.toLowerCase().replace("\"", "").replace("`", "").replaceAll("\\s+", "");
    }

    private static long countMatching(List<String> sql, String compactRegex) {
        return sql.stream().filter(statement -> compact(statement).matches(compactRegex)).count();
    }

    private static int indexOfFirstMatching(List<String> sql, String compactRegex) {
        for (int i = 0; i < sql.size(); i++) {
            if (compact(sql.get(i)).matches(compactRegex)) {
                return i;
            }
        }
        return -1;
    }

    private static void assertMatches(String compactRegex, String sql) {
        assertTrue(compact(sql).matches(compactRegex), "expected " + compactRegex + " but was:\n" + sql);
    }

    private static String insertInto(String table) {
        return "insertinto" + SCHEMA + table + "\\(.*";
    }

    private static String deleteFrom(String table, String idColumn) {
        return "deletefrom" + SCHEMA + table + "where" + idColumn + "=\\?";
    }

    /** "FIRST_NAME (DEPT_ID)" of each employee row, read back from the database. */
    private List<String> employeeRowsOf(Integer deptId) {
        flushAndClear();
        HrdbCascadeDepartment department = departmentDao.findById(deptId);
        return employeeDao.findAllChildren(HrdbCascadeEmployee.class, "department", department).stream()
            .map(employee -> employee.getFirstName() + " (" + employee.getDeptId() + ")")
            .sorted()
            .toList();
    }

    // ---- create ----

    @Test
    void createOfADepartmentWithEmployeesInsertsTheDepartmentThenEachEmployeeCarryingItsNewId() {
        HrdbCascadeDepartment engineering = engineeringWith(employee("Ann"), employee("Bob"));

        List<String> sql = sqlOf(() -> createAsTheServiceDoes(engineering));

        // The department first (its id is needed), then one INSERT per employee through the PERSIST cascade, then
        // the service's refresh.
        assertEquals(4, sql.size(), String.join("\n", sql));
        assertMatches(insertInto("hrdb_cascade_department"), sql.get(0));
        assertMatches(insertInto("hrdb_cascade_employee"), sql.get(1));
        assertMatches(insertInto("hrdb_cascade_employee"), sql.get(2));
        assertMatches("select.*from" + SCHEMA + "hrdb_cascade_department" + ALIAS + "where.*", sql.get(3));
        // @PostPersist ran before the employees' INSERTs, so each went in already pointing at the department.
        Integer deptId = engineering.getDeptId();
        assertEquals(List.of("Ann (" + deptId + ")", "Bob (" + deptId + ")"), employeeRowsOf(deptId));
    }

    // ---- create with an existing employee or a preset id ----
    //
    // The save of Hibernate 5 that 12.1 ran (Session.save with the SAVE_UPDATE cascade) updated a child that already
    // had a row and ignored an id set on an entity whose id the database generates. Persist takes only new objects and
    // the cascade is now PERSIST and MERGE, so WMSessionTemplate.save merges such a child and clears such an id first;
    // without that both fail with "detached entity passed to persist".

    @Test
    void createOfADepartmentHoldingAnExistingEmployeeMovesThatEmployeeAndInsertsTheNewOne() {
        HrdbCascadeDepartment sales = createAsTheServiceDoes(engineeringWith(employee("Ann")));
        Integer salesId = sales.getDeptId();
        Integer annId = sales.getEmployees().get(0).getEmpId();
        flushAndClear();
        // As a REST request delivers it: new, detached objects. Ann has a row already, Cat does not.
        HrdbCascadeEmployee ann = employee("Annie");
        ann.setEmpId(annId);
        HrdbCascadeDepartment research = engineeringWith(ann, employee("Cat"));
        research.setName("Research");

        List<String> sql = sqlOf(() -> {
            createAsTheServiceDoes(research);
            hibernateTemplate.flush();
        });

        // Research and Cat are inserted; Ann is updated, not inserted a second time.
        assertEquals(1, countMatching(sql, insertInto("hrdb_cascade_department")), String.join("\n", sql));
        assertEquals(1, countMatching(sql, insertInto("hrdb_cascade_employee")), String.join("\n", sql));
        assertEquals(1, countMatching(sql, "update" + SCHEMA + "hrdb_cascade_employeeset.*whereemp_id=\\?"),
            String.join("\n", sql));
        Integer researchId = research.getDeptId();
        assertEquals(List.of("Annie (" + researchId + ")", "Cat (" + researchId + ")"), employeeRowsOf(researchId));
        assertEquals(List.of(), employeeRowsOf(salesId));
        assertEquals(2, employeeDao.count());
    }

    @Test
    void createOfADepartmentHoldingAnExistingEmployeeThatPointsBackAtItMovesThatEmployee() {
        // The generated create of a department with an assigned id points each employee at the department before it
        // calls the DAO (setRelatedProperties in service_impl.ftl), and a client may send the reference too.
        HrdbCascadeDepartment sales = createAsTheServiceDoes(engineeringWith(employee("Ann")));
        Integer salesId = sales.getDeptId();
        Integer annId = sales.getEmployees().get(0).getEmpId();
        flushAndClear();
        HrdbCascadeEmployee ann = employee("Annie");
        ann.setEmpId(annId);
        HrdbCascadeDepartment research = engineeringWith(ann);
        research.setName("Research");
        ann.setDepartment(research);

        createAsTheServiceDoes(research);
        hibernateTemplate.flush();

        Integer researchId = research.getDeptId();
        assertEquals(List.of("Annie (" + researchId + ")"), employeeRowsOf(researchId));
        assertEquals(List.of(), employeeRowsOf(salesId));
        assertEquals(2, departmentDao.count());
    }

    @Test
    void createOfAnIdentityEntityWithItsIdSetInsertsItUnderAGeneratedId() {
        HrdbCascadeDepartment research = engineeringWith();
        research.setName("Research");
        research.setDeptId(4242);

        List<String> sql = sqlOf(() -> {
            createAsTheServiceDoes(research);
            hibernateTemplate.flush();
        });

        // As Hibernate 5 save did: the caller's id is ignored and the database generates one.
        assertEquals(1, countMatching(sql, insertInto("hrdb_cascade_department")), String.join("\n", sql));
        assertNotEquals(4242, research.getDeptId());
        flushAndClear();
        assertEquals("Research", departmentDao.findById(research.getDeptId()).getName());
        assertEquals(1, departmentDao.count());
    }

    @Test
    void createOfADepartmentHoldingAnEmployeeIdWithNoRowFailsWithAnOptimisticLockingException() {
        // An id with no row: Hibernate 5 tried to update it and failed at flush (StaleStateException). It must not be
        // inserted as a new employee.
        HrdbCascadeEmployee ghost = employee("Ghost");
        ghost.setEmpId(999_999);
        HrdbCascadeDepartment research = engineeringWith(ghost, employee("Cat"));
        research.setName("Research");

        RuntimeException thrown = assertThrows(RuntimeException.class, () -> {
            createAsTheServiceDoes(research);
            hibernateTemplate.flush();
        });

        assertTrue(causedByOptimisticLocking(thrown), thrown.toString());
    }

    private static boolean causedByOptimisticLocking(Throwable thrown) {
        for (Throwable cause = thrown; cause != null; cause = cause.getCause()) {
            String name = cause.getClass().getSimpleName();
            if (name.contains("OptimisticLock") || name.contains("StaleObjectState") || name.contains("StaleState")) {
                return true;
            }
        }
        return false;
    }

    // ---- update (cascade replace) ----

    // WMSessionTemplate.update persists the new employee itself before it merges, as the update of Hibernate 5 saved
    // it, so the generated update's findRemainingChildren(..., employees) gets managed employees.
    @Test
    void theServiceUpdateInsertsANewEmployeeAndUpdatesAListedOneThroughTheCascade() {
        HrdbCascadeDepartment engineering = createAsTheServiceDoes(engineeringWith(employee("Ann"), employee("Bob")));
        Integer annId = engineering.getEmployees().get(0).getEmpId();
        flushAndClear();
        // As a REST request delivers it: new, detached objects. Ann is renamed, Cat is new, Bob is left out.
        HrdbCascadeEmployee ann = employee("Annie");
        ann.setEmpId(annId);
        HrdbCascadeDepartment request = engineeringWith(ann, employee("Cat"));
        request.setDeptId(engineering.getDeptId());
        request.setName("Engineering and Design");

        List<String> sql = sqlOf(() -> {
            updateAsTheServiceDoes(request);
            hibernateTemplate.flush();
        });

        assertEquals(1, countMatching(sql, "update" + SCHEMA + "hrdb_cascade_departmentsetname=\\?wheredept_id=\\?"),
            String.join("\n", sql));
        assertEquals(1, countMatching(sql, insertInto("hrdb_cascade_employee")), String.join("\n", sql));
        assertEquals(1, countMatching(sql, "update" + SCHEMA + "hrdb_cascade_employeeset.*whereemp_id=\\?"),
            String.join("\n", sql));
        Integer deptId = engineering.getDeptId();
        assertEquals(List.of("Annie (" + deptId + ")", "Cat (" + deptId + ")"), employeeRowsOf(deptId));
    }

    @Test
    void theServiceUpdateFindsTheEmployeesLeftOutOfTheListAndDeletesThem() {
        HrdbCascadeDepartment engineering = createAsTheServiceDoes(engineeringWith(employee("Ann"), employee("Bob")));
        Integer annId = engineering.getEmployees().get(0).getEmpId();
        flushAndClear();
        HrdbCascadeEmployee ann = employee("Ann");
        ann.setEmpId(annId);
        HrdbCascadeDepartment request = engineeringWith(ann);
        request.setDeptId(engineering.getDeptId());

        List<String> sql = sqlOf(() -> {
            updateAsTheServiceDoes(request);
            hibernateTemplate.flush();
        });

        // findRemainingChildren: the department's employees other than the listed ones.
        int remaining = indexOfFirstMatching(sql, "select.*from" + SCHEMA + "hrdb_cascade_employee" + ALIAS
            + "where[a-z0-9_]+\\.dept_id=\\?and\\(?[a-z0-9_]+\\.emp_idnotin\\(\\?\\)\\)?");
        int delete = indexOfFirstMatching(sql, deleteFrom("hrdb_cascade_employee", "emp_id"));
        assertTrue(remaining >= 0 && delete > remaining, String.join("\n", sql));
        assertEquals(1, countMatching(sql, deleteFrom("hrdb_cascade_employee", "emp_id")), String.join("\n", sql));
        assertEquals(List.of("Ann (" + engineering.getDeptId() + ")"), employeeRowsOf(engineering.getDeptId()));
    }

    // ---- delete ----

    @Test
    void deleteWithCascadeRemoveLoadsTheEmployeesAndDeletesEachBeforeTheDepartment() {
        HrdbCascadeDepartment engineering = createAsTheServiceDoes(engineeringWith(employee("Ann"), employee("Bob")));
        flushAndClear();

        // DepartmentServiceImpl.delete(id): findById, then delete. The DELETEs go out at flush.
        List<String> sql = sqlOf(() -> {
            departmentDao.delete(departmentDao.findById(engineering.getDeptId()));
            hibernateTemplate.flush();
        });

        // The department, its employees (to cascade the remove to), each employee's DELETE, then the department's.
        assertEquals(5, sql.size(), String.join("\n", sql));
        assertMatches("select.*from" + SCHEMA + "hrdb_cascade_employee" + ALIAS + "where[a-z0-9_]+\\.dept_id=\\?",
            sql.get(1));
        assertMatches(deleteFrom("hrdb_cascade_employee", "emp_id"), sql.get(2));
        assertMatches(deleteFrom("hrdb_cascade_employee", "emp_id"), sql.get(3));
        assertMatches(deleteFrom("hrdb_cascade_department", "dept_id"), sql.get(4));
        flushAndClear();
        assertEquals(0, employeeDao.count());
        assertEquals(0, departmentDao.count());
    }

    @Test
    @Tag("known-bug")
    void deleteWithCascadeRemoveDetachUnlinksEachEmployeeThenDeletesTheDepartment() {
        // Known bug, in Studio's entity template: the generated setDepartment (HrdbEmployee, as generated) only copies
        // the id when the department is not null, so setDepartment(null) leaves deptId - the column that is written -
        // unchanged. The employee is not dirty and no UPDATE is sent. Hibernate 5 then sent the department's DELETE and
        // the foreign key rejected it; Hibernate 7 rejects the flush itself, the employee still referring to the
        // department being removed. The correct behaviour is an UPDATE setting each employee's DEPT_ID to null, then
        // the DELETE. (The generated REST controller calls delete(id), which does not detach; delete(Department) is
        // reached from custom code.)
        TestHrdbDepartmentDao hrdbDepartmentDao = new TestHrdbDepartmentDao(hibernateTemplate);
        TestHrdbEmployeeDao hrdbEmployeeDao = new TestHrdbEmployeeDao(hibernateTemplate);
        HrdbDepartment sales = new HrdbDepartment();
        sales.setName("Sales");
        sales.setDeptCode("SAL");
        hrdbDepartmentDao.create(sales);
        HrdbEmployee xi = new HrdbEmployee();
        xi.setFirstName("Xi");
        xi.setDepartment(sales);
        hrdbEmployeeDao.create(xi);
        flushAndClear();
        HrdbDepartment department = hrdbDepartmentDao.findById(sales.getDeptId());

        List<String> sql = sqlOf(() -> {
            deleteDetachingTheEmployeesAsTheServiceDoes(hrdbDepartmentDao, hrdbEmployeeDao, department);
            hibernateTemplate.flush();
        });

        assertEquals(1, countMatching(sql, "update" + SCHEMA + "hrdb_employee.*"), String.join("\n", sql));
    }
}
