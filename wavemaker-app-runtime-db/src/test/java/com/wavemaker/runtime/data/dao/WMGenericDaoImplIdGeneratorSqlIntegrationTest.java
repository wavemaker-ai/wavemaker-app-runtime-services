/*******************************************************************************
 * Copyright (C) 2025-2026 WaveMaker, Inc. All Rights Reserved.
 *
 * This software is the confidential and proprietary information of WaveMaker, Inc.
 * You shall not disclose such Confidential Information and shall use it only in accordance with the
 * terms of the source code license agreement you entered into with WaveMaker, Inc.
 ******************************************************************************/
package com.wavemaker.runtime.data.dao;

import java.util.List;

import org.hibernate.engine.spi.SessionFactoryImplementor;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.wavemaker.runtime.data.support.AbstractHibernateIntegrationTest;
import com.wavemaker.runtime.data.support.TestHrdbDocumentDao;
import com.wavemaker.runtime.data.support.TestHrdbProjectDao;
import com.wavemaker.runtime.data.support.entity.HrdbDocument;
import com.wavemaker.runtime.data.support.entity.HrdbProject;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

/**
 * The SQL {@link WMGenericDaoImpl#create} sends for the two Studio id generators that, unlike IDENTITY (see
 * {@link WMGenericDaoImplSqlIntegrationTest}), fetch the id before the INSERT: SEQUENCE and UNIQUE_ID
 * (wavemaker-studio-app-db-impl, templates/data/pojo/generatorAnnotations.ftl). Both are expected to change with the
 * Hibernate upgrade - the dialect API that builds the sequence call is rewritten in Hibernate 6, and the "guid"
 * generator UNIQUE_ID names is already deprecated in Hibernate 5 - so these pin the statements a create sends today.
 */
class WMGenericDaoImplIdGeneratorSqlIntegrationTest extends AbstractHibernateIntegrationTest {

    // Postgres schema-qualifies names (hibernate.default_schema); HSQLDB does not.
    private static final String SCHEMA = "([a-z0-9_]+\\.)?";

    private static final String UUID = "[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}";

    private TestHrdbProjectDao projectDao;
    private TestHrdbDocumentDao documentDao;

    @BeforeEach
    void createDaos() {
        projectDao = new TestHrdbProjectDao(hibernateTemplate);
        documentDao = new TestHrdbDocumentDao(hibernateTemplate);
    }

    private static HrdbProject project(String name) {
        HrdbProject project = new HrdbProject();
        project.setName(name);
        return project;
    }

    private static HrdbDocument document(String title) {
        HrdbDocument document = new HrdbDocument();
        document.setTitle(title);
        return document;
    }

    private List<String> sqlOf(Runnable action) {
        sqlRecorder.clear();
        action.run();
        return sqlRecorder.statements();
    }

    /**
     * Lower case, without quote characters (MySQL's backticks too) or any whitespace: WMHSQLDialect "quotes" names
     * with spaces, e.g. "insert into  HRDB_PROJECT  ( NAME , ...", so only this form reads the same on HSQLDB,
     * Postgres and MySQL.
     */
    private static String compact(String sql) {
        return sql.toLowerCase().replace("\"", "").replace("`", "").replace("'", "").replaceAll("\\s+", "");
    }

    private static void assertMatches(String compactRegex, String sql) {
        assertTrue(compact(sql).matches(compactRegex), "expected " + compactRegex + " but was:\n" + sql);
    }

    // ---- SEQUENCE: @SequenceGenerator(sequenceName = "`HRDB_PROJECT_SEQ`", allocationSize = 1) ----

    // MySQL has no sequences: Hibernate emulates one with a table, read on a connection of its own that sqlRecorder
    // does not see. Studio offers SEQUENCE ids only for databases that have sequences, never for MySQL.
    private static final String NO_SEQUENCES = "MySQL has no sequences; Studio offers no SEQUENCE id for it";

    @Test
    void aSequenceIdCreateGetsTheNextValueFromTheEntitysOwnSequenceThenInsertsWithIt() {
        assumeFalse(isMySql(), NO_SEQUENCES);
        HrdbProject project = project("Apollo");

        List<String> sql = sqlOf(() -> projectDao.create(project));

        assertEquals(2, sql.size(), String.join("\n", sql));
        // HSQLDB: "call next value for HRDB_PROJECT_SEQ"; Postgres: "select nextval ('HRDB_PROJECT_SEQ')".
        assertMatches("(callnextvaluefor|selectnextval\\()" + SCHEMA + "hrdb_project_seq\\)?", sql.get(0));
        // Unlike IDENTITY, the id is a column of the INSERT and its value is bound from Java.
        assertMatches("insertinto" + SCHEMA + "hrdb_project\\((name,project_id|project_id,name)\\)values\\(\\?,\\?\\)",
            sql.get(1));
        assertNotNull(project.getProjectId());
    }

    @Test
    void aSequenceIdCreateCallsTheSequenceOncePerRowAndTheIdsFollowOnByOne() {
        assumeFalse(isMySql(), NO_SEQUENCES);
        // allocationSize = 1: no block of ids is reserved, so every create asks the sequence and the ids it gets are
        // consecutive. A larger allocation (Hibernate 6+'s default is 50) would skip calls and leave gaps.
        List<HrdbProject> projects = List.of(project("Apollo"), project("Gemini"), project("Mercury"));

        List<String> sql = sqlOf(() -> projects.forEach(projectDao::create));

        assertEquals(3, sql.stream().filter(statement -> compact(statement).contains("hrdb_project_seq")).count(),
            String.join("\n", sql));
        int first = projects.get(0).getProjectId();
        assertEquals(List.of(first, first + 1, first + 2), projects.stream().map(HrdbProject::getProjectId).toList());
    }

    @Test
    void theIdTakenFromTheSequenceIsTheOneTheRowIsStoredUnder() {
        HrdbProject project = projectDao.create(project("Apollo"));
        flushAndClear();

        assertEquals("Apollo", projectDao.findById(project.getProjectId()).getName());
    }

    // ---- UNIQUE_ID: @GenericGenerator(strategy = "guid") (Studio offers it for SQL Server only) ----

    @Test
    void aUniqueIdCreateAsksTheDatabaseForANewGuidThenInsertsWithIt() {
        HrdbDocument document = document("Handbook");
        String dialectGuidSql = sessionFactory.unwrap(SessionFactoryImplementor.class)
            .getJdbcServices().getDialect().getSelectGUIDString();

        List<String> sql = sqlOf(() -> documentDao.create(document));

        assertEquals(2, sql.size(), String.join("\n", sql));
        // The dialect's own statement, e.g. SQL Server's "select newid()".
        assertEquals(dialectGuidSql, sql.get(0));
        assertMatches("insertinto" + SCHEMA + "hrdb_document\\((title,document_id|document_id,title)\\)values\\(\\?,\\?\\)",
            sql.get(1));
    }

    @Test
    void theGuidIsSetOnTheObjectAndIsTheIdTheRowIsStoredUnder() {
        HrdbDocument document = documentDao.create(document("Handbook"));
        flushAndClear();

        assertTrue(document.getDocumentId().toLowerCase().matches(UUID), document.getDocumentId());
        assertEquals("Handbook", documentDao.findById(document.getDocumentId()).getTitle());
    }

    @Test
    void everyUniqueIdCreateGetsADifferentGuid() {
        HrdbDocument handbook = documentDao.create(document("Handbook"));
        HrdbDocument policy = documentDao.create(document("Policy"));

        assertNotEquals(handbook.getDocumentId(), policy.getDocumentId());
    }
}
