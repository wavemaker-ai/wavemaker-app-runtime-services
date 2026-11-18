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
import org.springframework.data.domain.PageRequest;

import com.wavemaker.runtime.data.exception.EntityNotFoundException;
import com.wavemaker.runtime.data.support.AbstractHibernateIntegrationTest;
import com.wavemaker.runtime.data.support.TestHrdbAccountDao;
import com.wavemaker.runtime.data.support.TestHrdbActiveAccountDao;
import com.wavemaker.runtime.data.support.TestHrdbEmployeeSkillDao;
import com.wavemaker.runtime.data.support.TestHrdbFlagAccountDao;
import com.wavemaker.runtime.data.support.entity.HrdbAccount;
import com.wavemaker.runtime.data.support.entity.HrdbActiveAccount;
import com.wavemaker.runtime.data.support.entity.HrdbEmployeeSkill;
import com.wavemaker.runtime.data.support.entity.HrdbEmployeeSkillId;
import com.wavemaker.runtime.data.support.entity.HrdbFlagAccount;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

/**
 * {@link WMGenericDaoImpl} on entities in the shape Studio generates for Y/N and T/F boolean columns, a version column,
 * a table filter, an ASSIGNED id and a composite key (see {@link HrdbFlagAccount}, {@link HrdbAccount},
 * {@link HrdbActiveAccount} and {@link HrdbEmployeeSkill}) - the annotations Studio's templates changed or still emit
 * for Hibernate 7.
 */
class WMGenericDaoImplStudioAnnotationsIntegrationTest extends AbstractHibernateIntegrationTest {

    private TestHrdbAccountDao accountDao;
    private TestHrdbActiveAccountDao activeAccountDao;
    private TestHrdbEmployeeSkillDao skillDao;
    private TestHrdbFlagAccountDao flagAccountDao;

    @BeforeEach
    void createDaos() {
        flagAccountDao = new TestHrdbFlagAccountDao(hibernateTemplate);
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

    /**
     * A table or column name as plain SQL must write it. Hibernate created the names quoted and upper case: Postgres
     * needs the quotes to match them; HSQLDB folds an unquoted name to upper case and MySQL keeps it as written, so both
     * match it unquoted (in MySQL "..." would be a string, not a name).
     */
    private static String name(String name) {
        return isPostgres() ? "\"" + name + "\"" : name;
    }

    /** The ACTIVE and VERIFIED values as stored, read with plain SQL so no converter is involved. */
    private static List<String> storedFlags(int accountId) {
        Object[] row = hibernateTemplate.execute(session -> (Object[]) session.createNativeQuery(
                "select " + name("ACTIVE") + ", " + name("VERIFIED") + " from " + name("HRDB_FLAG_ACCOUNT")
                    + " where " + name("ACCOUNT_ID") + " = :id")
            .setParameter("id", accountId)
            .uniqueResult());
        return List.of(String.valueOf(row[0]), String.valueOf(row[1]));
    }

    /** Inserts a row with plain SQL, as the database already holds it or another client wrote it. */
    private static void insertFlags(int accountId, String active, String verified) {
        hibernateTemplate.execute(session -> session.createNativeMutationQuery(
                "insert into " + name("HRDB_FLAG_ACCOUNT") + " (" + name("ACCOUNT_ID") + ", " + name("ACTIVE") + ", "
                    + name("VERIFIED") + ") values (:id, :active, :verified)")
            .setParameter("id", accountId)
            .setParameter("active", active)
            .setParameter("verified", verified)
            .executeUpdate());
    }

    private static HrdbFlagAccount flagAccount(int id, Boolean active, Boolean verified) {
        HrdbFlagAccount account = new HrdbFlagAccount();
        account.setAccountId(id);
        account.setActive(active);
        account.setVerified(verified);
        return account;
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

    // ---- YES_OR_NO / TRUE_OR_FALSE: @Convert and the mapping on the getters ----
    //
    // On HrdbFlagAccount, whose flags are CHAR(1) columns as in a real database. Rows the tests read are inserted with
    // plain SQL, as existing data is, so a test passes only if the converter really turns 'Y'/'N' and 'T'/'F' into
    // booleans and back - writing a Boolean through Hibernate and reading the same Boolean back would pass without it.
    //
    // With the mapping on the getters (property access) the @Convert must be on the getter too, where Studio's template
    // emits it since WMS-32219: Hibernate ignores one on the field, and then a write stores '1' (HSQLDB, MySQL) or fails
    // with "value too long for type character(1)" (Postgres), and a filter on the column matches nothing or fails.

    @Test
    void aYesNoColumnIsStoredAsYOrNAndATrueFalseColumnAsTOrF() {
        flagAccountDao.create(flagAccount(1, true, true));
        flagAccountDao.create(flagAccount(2, false, false));
        flushAndClear();

        assertEquals(List.of("Y", "T"), storedFlags(1));
        assertEquals(List.of("N", "F"), storedFlags(2));
    }

    @Test
    void storedYNAndTFValuesAreReadAsBooleans() {
        insertFlags(1, "Y", "T");
        insertFlags(2, "N", "F");
        flushAndClear();

        HrdbFlagAccount yes = flagAccountDao.findById(1);
        HrdbFlagAccount no = flagAccountDao.findById(2);

        assertEquals(List.of(true, true), List.of(yes.getActive(), yes.getVerified()));
        assertEquals(List.of(false, false), List.of(no.getActive(), no.getVerified()));
    }

    @Test
    void aBooleanInAQueryFilterIsComparedWithTheStoredYNOrTFValue() {
        // A grid filter on the column: true has to be bound as 'Y' or 'T' to match the stored value.
        insertFlags(1, "Y", "T");
        insertFlags(2, "Y", "F");
        insertFlags(3, "N", "F");
        flushAndClear();

        assertEquals(2, flagAccountDao.count("active = true"));
        assertEquals(1, flagAccountDao.count("verified = true"));
        assertEquals(2, flagAccountDao.count("verified = false"));
    }

    // ---- Table filter: @SQLRestriction("`ACTIVE` = 1") ----

    // Skipped on HSQLDB: WMHSQLDialect's quote character is a space, so Hibernate reads every space in the filter as the
    // start of a quoted name and prefixes the alias there - "`ACTIVE` = 1" renders as "ha1_0. ACTIVE ha1_0. = 1" and
    // "ACTIVE = 1" as "ha1_0.ACTIVEha1_0. = 1". HSQLDB rejects both; count() logs the error and returns
    // Integer.MAX_VALUE. Hibernate 5 renders the same, so it is not an upgrade regression.
    @Test
    void theTableFilterHidesRowsItExcludesFromListAndCount() {
        assumeFalse(testDb() == TestDb.HSQLDB,
            "WMHSQLDialect breaks a table filter containing a space (also on Hibernate 5)");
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
