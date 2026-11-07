/*******************************************************************************
 * Copyright (C) 2025-2026 WaveMaker, Inc. All Rights Reserved.
 *
 * This software is the confidential and proprietary information of WaveMaker, Inc.
 * You shall not disclose such Confidential Information and shall use it only in accordance with the
 * terms of the source code license agreement you entered into with WaveMaker, Inc.
 ******************************************************************************/
package com.wavemaker.runtime.data.dao;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.wavemaker.runtime.data.support.AbstractHibernateIntegrationTest;
import com.wavemaker.runtime.data.support.entity.CascadeDept;
import com.wavemaker.runtime.data.support.entity.CascadeEmp;
import com.wavemaker.runtime.data.support.entity.CascadeTask;
import com.wavemaker.runtime.data.support.entity.UncascadedDept;
import com.wavemaker.runtime.data.support.entity.UncascadedEmp;
import com.wavemaker.runtime.data.util.DaoUtils;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * {@link WMSessionTemplate#update} for the cascade settings of a Studio relation. Cascade off gives the parent no
 * collection, so there is nothing to cascade. Cascade on, with cascade remove NONE or DETACH, maps the collection with
 * PERSIST and MERGE (here {@link CascadeDept}); cascade remove REMOVE adds REMOVE, which does not change the update and
 * is covered with the Studio-shaped HrdbCascadeDepartment in WMGenericDaoImplCascadeSqlIntegrationTest. Cascade replace
 * is the generated service's findRemainingChildren call after the update, which these tests make with
 * {@link #remainingEmps}: it binds the request's own employees, so they have to be managed, with ids.
 */
class WMSessionTemplateUpdateCascadeIntegrationTest extends AbstractHibernateIntegrationTest {

    private static CascadeEmp emp(String name) {
        CascadeEmp emp = new CascadeEmp();
        emp.name = name;
        return emp;
    }

    private static CascadeTask task(String title) {
        CascadeTask task = new CascadeTask();
        task.title = title;
        return task;
    }

    private static CascadeEmp emp(Integer id, String name) {
        CascadeEmp emp = emp(name);
        emp.id = id;
        return emp;
    }

    /** A stored department with the employees, each pointing at it. */
    private CascadeDept stored(CascadeEmp... emps) {
        CascadeDept dept = new CascadeDept();
        dept.name = "Engineering";
        for (CascadeEmp emp : emps) {
            emp.dept = dept;
            dept.emps.add(emp);
        }
        hibernateTemplate.save(dept);
        flushAndClear();
        return dept;
    }

    /** The department as a REST request delivers it: new, detached objects, the employees pointing at it. */
    private static CascadeDept request(CascadeDept stored, String name, CascadeEmp... emps) {
        CascadeDept request = new CascadeDept();
        request.id = stored.id;
        request.name = name;
        for (CascadeEmp emp : emps) {
            emp.dept = request;
            request.emps.add(emp);
        }
        return request;
    }

    /** The generated service's findRemainingChildren after the update, with the request's employees. */
    private List<CascadeEmp> remainingEmps(CascadeDept request) {
        return hibernateTemplate.execute(session -> DaoUtils.findAllRemainingChildren(session, CascadeEmp.class,
            new DaoUtils.ChildrenFilter<>("dept", request, request.emps)));
    }

    private List<String> empNames(CascadeDept dept) {
        flushAndClear();
        return hibernateTemplate.execute(session -> session
            .createQuery("select e.name from CascadeEmp e where e.dept.id = :id order by e.name", String.class)
            .setParameter("id", dept.id).list());
    }

    private List<String> taskTitles(CascadeEmp emp) {
        flushAndClear();
        return hibernateTemplate.execute(session -> session
            .createQuery("select t.title from CascadeTask t where t.emp.id = :id order by t.title", String.class)
            .setParameter("id", emp.id).list());
    }

    private String deptName(CascadeDept dept) {
        flushAndClear();
        return hibernateTemplate.execute(session -> session.find(CascadeDept.class, dept.id).name);
    }

    // ---- cascade on, PERSIST + MERGE (cascade remove NONE or DETACH) ----

    @Test
    void aNewChildIsSavedAsTheCallersOwnObjectSoTheRemainingChildrenQueryBindsIt() {
        CascadeDept stored = stored(emp("Ann"), emp("Bob"));
        Integer annId = empIds(stored).get("Ann");
        CascadeEmp cat = emp("Cat");
        CascadeDept request = request(stored, "Engineering and Design", emp(annId, "Annie"), cat);

        hibernateTemplate.update(request);

        assertNotNull(cat.id, "the caller's new employee is saved itself, not only a merged copy of it");
        List<CascadeEmp> remaining = remainingEmps(request);
        assertEquals(List.of("Bob"), remaining.stream().map(emp -> emp.name).toList());
        assertEquals(List.of("Annie", "Bob", "Cat"), empNames(stored));
        assertEquals("Engineering and Design", deptName(stored));
    }

    @Test
    void aRequestOfOnlyNewChildrenSavesEachOfThemAndLeavesTheStoredOnesAsTheRemainingChildren() {
        CascadeDept stored = stored(emp("Ann"), emp("Bob"));
        CascadeEmp cat = emp("Cat");
        CascadeEmp dan = emp("Dan");
        CascadeDept request = request(stored, "Engineering", cat, dan);

        hibernateTemplate.update(request);

        assertNotNull(cat.id);
        assertNotNull(dan.id);
        assertEquals(List.of("Ann", "Bob"), remainingEmps(request).stream().map(emp -> emp.name).sorted().toList());
        assertEquals(List.of("Ann", "Bob", "Cat", "Dan"), empNames(stored));
    }

    @Test
    void aRequestOfOnlyStoredChildrenSavesNothingNew() {
        CascadeDept stored = stored(emp("Ann"), emp("Bob"));
        Integer annId = empIds(stored).get("Ann");
        Integer bobId = empIds(stored).get("Bob");
        CascadeDept request = request(stored, "Engineering", emp(annId, "Annie"), emp(bobId, "Bob"));

        sqlRecorder.clear();
        hibernateTemplate.update(request);
        hibernateTemplate.flush();
        List<String> sql = sqlRecorder.statements();

        assertEquals(0, sql.stream().filter(statement -> statement.toLowerCase().contains("insert")).count(),
            String.join("\n", sql));
        assertEquals(List.of(), remainingEmps(request));
        assertEquals(List.of("Annie", "Bob"), empNames(stored));
    }

    @Test
    void aNewChildWithNewTasksSavesTheTasksThroughItsOwnCascade() {
        CascadeDept stored = stored(emp("Ann"));
        CascadeEmp cat = emp("Cat");
        CascadeTask review = task("review");
        review.emp = cat;
        cat.tasks.add(review);
        CascadeDept request = request(stored, "Engineering", cat);

        hibernateTemplate.update(request);

        assertNotNull(cat.id);
        assertEquals(List.of("review"), taskTitles(cat));
        assertEquals(List.of("Ann", "Cat"), empNames(stored));
    }

    @Test
    void aStoredChildWithANewTaskSavesTheTaskThroughTheMerge() {
        CascadeDept stored = stored(emp("Ann"));
        Integer annId = empIds(stored).get("Ann");
        CascadeEmp ann = emp(annId, "Ann");
        CascadeTask review = task("review");
        review.emp = ann;
        ann.tasks.add(review);
        CascadeDept request = request(stored, "Engineering", ann);

        hibernateTemplate.update(request);

        assertEquals(List.of(), remainingEmps(request));
        assertEquals(List.of("review"), taskTitles(ann));
    }

    @Test
    void aRequestWithAnEmptyListOfChildrenUpdatesTheParentAndKeepsTheStoredChildren() {
        CascadeDept stored = stored(emp("Ann"));
        CascadeDept request = request(stored, "Renamed");

        hibernateTemplate.update(request);

        assertEquals("Renamed", deptName(stored));
        assertEquals(List.of("Ann"), empNames(stored));
    }

    @Test
    void aRequestWithAnUninitializedChildrenCollectionUpdatesTheParentWithoutLoadingIt() {
        CascadeDept stored = stored(emp("Ann"));
        CascadeDept detached = hibernateTemplate.execute(session -> {
            CascadeDept loaded = session.find(CascadeDept.class, stored.id);
            session.detach(loaded);
            return loaded;
        });
        detached.name = "Renamed";

        hibernateTemplate.update(detached);

        assertEquals("Renamed", deptName(stored));
        assertEquals(List.of("Ann"), empNames(stored));
    }

    // ---- no cascade on the collection (not generated by Studio) ----

    @Test
    void aNewChildOfACollectionWithoutCascadeIsLeftUnsavedByTheUpdate() {
        UncascadedDept stored = new UncascadedDept();
        stored.name = "Sales";
        hibernateTemplate.save(stored);
        flushAndClear();
        UncascadedEmp xi = new UncascadedEmp();
        xi.name = "Xi";
        UncascadedDept request = new UncascadedDept();
        request.id = stored.id;
        request.name = "Sales";
        xi.dept = request;
        request.emps = new ArrayList<>(List.of(xi));

        hibernateTemplate.update(request);
        hibernateTemplate.flush();

        assertNull(xi.id, "without a cascade the update leaves the new child to the caller");
        Long rows = hibernateTemplate.execute(session -> session
            .createQuery("select count(e) from UncascadedEmp e", Long.class).uniqueResult());
        assertEquals(Long.valueOf(0), rows);
    }

    private Map<String, Integer> empIds(CascadeDept dept) {
        flushAndClear();
        Map<String, Integer> ids = new HashMap<>();
        hibernateTemplate.execute(session -> session
            .createQuery("from CascadeEmp e where e.dept.id = :id", CascadeEmp.class)
            .setParameter("id", dept.id).list()).forEach(emp -> ids.put(emp.name, emp.id));
        return ids;
    }
}
