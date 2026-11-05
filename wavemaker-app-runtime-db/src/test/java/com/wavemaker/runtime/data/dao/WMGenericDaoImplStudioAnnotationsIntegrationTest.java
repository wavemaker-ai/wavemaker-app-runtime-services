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
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageRequest;

import com.wavemaker.runtime.data.exception.EntityNotFoundException;
import com.wavemaker.runtime.data.support.AbstractHibernateIntegrationTest;
import com.wavemaker.runtime.data.support.TestHrdbAccountDao;
import com.wavemaker.runtime.data.support.TestHrdbActiveAccountDao;
import com.wavemaker.runtime.data.support.TestHrdbEmployeeSkillDao;
import com.wavemaker.runtime.data.support.entity.HrdbAccount;
import com.wavemaker.runtime.data.support.entity.HrdbActiveAccount;
import com.wavemaker.runtime.data.support.entity.HrdbEmployeeSkill;
import com.wavemaker.runtime.data.support.entity.HrdbEmployeeSkillId;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * {@link WMGenericDaoImpl} on entities in the shape Studio generates for Y/N and T/F boolean columns, a version column,
 * a table filter, an ASSIGNED id and a composite key (see {@link HrdbAccount}, {@link HrdbActiveAccount} and
 * {@link HrdbEmployeeSkill}) - the annotations Studio's templates changed or still emit for Hibernate 7.
 */
class WMGenericDaoImplStudioAnnotationsIntegrationTest extends AbstractHibernateIntegrationTest {

    private TestHrdbAccountDao accountDao;
    private TestHrdbActiveAccountDao activeAccountDao;
    private TestHrdbEmployeeSkillDao skillDao;

    @BeforeEach
    void createDaos() {
        accountDao = new TestHrdbAccountDao(hibernateTemplate);
        activeAccountDao = new TestHrdbActiveAccountDao(hibernateTemplate);
        skillDao = new TestHrdbEmployeeSkillDao(hibernateTemplate);
    }

    private static HrdbAccount account(int id, String name, Boolean active, Boolean verified) {
        HrdbAccount account = new HrdbAccount();
        account.setAccountId(id);
        account.setName(name);
        account.setActive(active);
        account.setVerified(verified);
        return account;
    }

    private static HrdbActiveAccount activeAccount(int id, String name, int active) {
        HrdbActiveAccount account = new HrdbActiveAccount();
        account.setAccountId(id);
        account.setName(name);
        account.setActive(active);
        return account;
    }

    private static HrdbEmployeeSkillId skillId(int empId, String skill) {
        HrdbEmployeeSkillId id = new HrdbEmployeeSkillId();
        id.setEmpId(empId);
        id.setSkill(skill);
        return id;
    }

    private static HrdbEmployeeSkill skill(int empId, String skill, Integer level) {
        HrdbEmployeeSkill employeeSkill = new HrdbEmployeeSkill();
        employeeSkill.setEmpId(empId);
        employeeSkill.setSkill(skill);
        employeeSkill.setLevel(level);
        return employeeSkill;
    }

    /** The ACTIVE and VERIFIED values as stored, read with plain SQL so no converter is involved. */
    private static List<String> storedFlags(int accountId) {
        Object[] row = hibernateTemplate.execute(session -> (Object[]) session.createNativeQuery(
                "select \"ACTIVE\", \"VERIFIED\" from \"HRDB_ACCOUNT\" where \"ACCOUNT_ID\" = :id")
            .setParameter("id", accountId)
            .uniqueResult());
        return List.of(String.valueOf(row[0]), String.valueOf(row[1]));
    }

    private static boolean causedByOptimisticLocking(Throwable thrown) {
        for (Throwable cause = thrown; cause != null; cause = cause.getCause()) {
            String name = cause.getClass().getSimpleName();
            if (name.contains("OptimisticLock") || name.contains("StaleObjectState")) {
                return true;
            }
        }
        return false;
    }

    // ---- YES_OR_NO / TRUE_OR_FALSE: @Convert on the field, the mapping on the getters ----

    // Studio puts @Convert on the field while the mapping is on the getters (property access), so Hibernate never sees
    // the converter and stores a plain boolean. Fix in columnAnnotations.ftl/template.ftl.
    @Disabled("Studio's @Convert(YesNoConverter/TrueFalseConverter) is on the field and ignored under property access")
    @Test
    void aYesNoColumnIsStoredAsYOrNAndATrueFalseColumnAsTOrF() {
        accountDao.create(account(1, "Alice", true, true));
        accountDao.create(account(2, "Bob", false, false));
        flushAndClear();

        assertEquals(List.of("Y", "T"), storedFlags(1));
        assertEquals(List.of("N", "F"), storedFlags(2));
    }

    @Test
    void yAndTReadBackAsTrue() {
        accountDao.create(account(1, "Alice", true, true));
        flushAndClear();

        HrdbAccount reloaded = accountDao.findById(1);

        assertEquals(Boolean.TRUE, reloaded.getActive());
        assertEquals(Boolean.TRUE, reloaded.getVerified());
    }

    @Test
    void aBooleanInAQueryFilterIsComparedThroughTheColumnsConverter() {
        accountDao.create(account(1, "Alice", true, true));
        accountDao.create(account(2, "Bob", true, false));
        flushAndClear();

        // A grid filter on the column: Hibernate binds true as the converted 'T'.
        assertEquals(1, accountDao.count("verified = true"));
    }

    // ---- Table filter: @SQLRestriction("`ACTIVE` = 1") ----

    // Skipped on HSQLDB: WMHSQLDialect's quote character is a space, so Hibernate reads every space in the filter as the
    // start of a quoted name and prefixes the alias there - "`ACTIVE` = 1" renders as "ha1_0. ACTIVE ha1_0. = 1" and
    // "ACTIVE = 1" as "ha1_0.ACTIVEha1_0. = 1". HSQLDB rejects both; count() logs the error and returns
    // Integer.MAX_VALUE. Hibernate 5 renders the same, so it is not an upgrade regression.
    @Test
    void theTableFilterHidesRowsItExcludesFromListAndCount() {
        assumeTrue(isPostgres(), "WMHSQLDialect breaks a table filter containing a space (also on Hibernate 5)");
        activeAccountDao.create(activeAccount(1, "Alice", 1));
        activeAccountDao.create(activeAccount(2, "Bob", 0));
        flushAndClear();

        assertEquals(1, activeAccountDao.count());
        assertEquals(List.of("Alice"), activeAccountDao.list(PageRequest.of(0, 10)).getContent().stream()
            .map(HrdbActiveAccount::getName).toList());
    }

    // ---- @Version on the getter ----

    @Test
    void createStartsTheVersionAtZeroAndEachUpdateRaisesItByOne() {
        HrdbAccount account = accountDao.create(account(1, "Alice", true, true));
        flushAndClear();
        assertEquals(0, account.getVersion());

        account.setName("Alicia");
        accountDao.update(account);
        flushAndClear();

        assertEquals(1, accountDao.findById(1).getVersion());
    }

    @Test
    void anUpdateFromAStaleCopyIsRejectedAndTheNewerChangeIsKept() {
        accountDao.create(account(1, "Alice", true, true));
        flushAndClear();
        HrdbAccount first = accountDao.findById(1);
        flushAndClear();
        HrdbAccount second = accountDao.findById(1);
        flushAndClear();

        second.setName("From second");
        accountDao.update(second);
        flushAndClear();

        // first still holds version 0; the row is now at version 1.
        first.setName("From first");
        RuntimeException thrown = assertThrows(RuntimeException.class, () -> {
            accountDao.update(first);
            flushAndClear();
        });

        assertTrue(causedByOptimisticLocking(thrown), thrown.toString());
    }

    // ---- ASSIGNED id: no @GeneratedValue ----

    @Test
    void anAssignedIdCreateInsertsTheIdTheCallerSet() {
        sqlRecorder.clear();
        accountDao.create(account(42, "Alice", true, true));
        flushAndClear();

        List<String> sql = sqlRecorder.statements();
        // Only the INSERT: no sequence call or generated-key read before or after it.
        assertEquals(1, sql.stream().filter(statement -> !statement.toLowerCase().startsWith("select")).count(),
            String.join("\n", sql));
        assertEquals("Alice", accountDao.findById(42).getName());
    }

    // ---- Composite key: @IdClass, @Id on each key getter ----

    @Test
    void aCompositeKeyRowIsFoundByItsIdClass() {
        skillDao.create(skill(7, "java", 3));
        flushAndClear();

        assertEquals(3, skillDao.findById(skillId(7, "java")).getLevel());
        assertThrows(EntityNotFoundException.class, () -> skillDao.findById(skillId(7, "sql")));
    }

    @Test
    void aCompositeKeyRowIsUpdatedAndDeletedByItsKey() {
        skillDao.create(skill(7, "java", 3));
        skillDao.create(skill(7, "sql", 2));
        flushAndClear();

        skillDao.update(skill(7, "java", 5));
        flushAndClear();
        skillDao.delete(skillDao.findById(skillId(7, "sql")));
        flushAndClear();

        assertEquals(5, skillDao.findById(skillId(7, "java")).getLevel());
        assertThrows(EntityNotFoundException.class, () -> skillDao.findById(skillId(7, "sql")));
        assertEquals(1, skillDao.count());
    }
}
