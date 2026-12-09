/*******************************************************************************
 * Copyright (C) 2025-2026 WaveMaker, Inc. All Rights Reserved.
 *
 * This software is the confidential and proprietary information of WaveMaker, Inc.
 * You shall not disclose such Confidential Information and shall use it only in accordance with the
 * terms of the source code license agreement you entered into with WaveMaker, Inc.
 ******************************************************************************/
package com.wavemaker.runtime.data.dao;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.lang.reflect.Method;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Time;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TimeZone;

import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.usermodel.WorkbookFactory;
import org.hibernate.engine.jdbc.connections.spi.ConnectionProvider;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.data.domain.PageRequest;
import org.springframework.transaction.support.DefaultTransactionDefinition;

import com.wavemaker.runtime.commons.file.model.ExportType;
import com.wavemaker.runtime.data.dao.query.WMQueryExecutorImpl;
import com.wavemaker.runtime.data.export.DataExportOptions;
import com.wavemaker.runtime.data.export.ExportOptions;
import com.wavemaker.runtime.data.export.FieldInfo;
import com.wavemaker.runtime.data.expression.AttributeType;
import com.wavemaker.runtime.data.expression.QueryFilter;
import com.wavemaker.runtime.data.expression.Type;
import com.wavemaker.runtime.data.model.QueryProcedureInput;
import com.wavemaker.runtime.data.model.queries.QueryType;
import com.wavemaker.runtime.data.model.queries.RuntimeQuery;
import com.wavemaker.runtime.data.support.AbstractHibernateIntegrationTest;
import com.wavemaker.runtime.data.support.TestHrdbMySqlTypedRowDao;
import com.wavemaker.runtime.data.support.entity.HrdbMySqlTypedRow;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The MySQL column types other databases do not have, through a generated entity ({@link HrdbMySqlTypedRow}, mapped
 * as Studio maps them), {@link WMGenericDaoImpl} and native queries; run only with {@code -Dwm.test.db=mysql}.
 *
 * <p>Every test states the correct behaviour, so a failing test is a bug to fix, not an expectation to change. The
 * ones failing today are tagged known-bug, each with the bug it shows, and run with {@code -PknownBugs}. Rows
 * the reading tests need are written by another client (committed plain SQL), as an existing database holds them; rows
 * the app writes are read back with plain SQL on the test's own connection, so no mapping is involved.
 */
@EnabledIfSystemProperty(named = "wm.test.db", matches = "mysql")
class MySqlColumnTypesIntegrationTest extends AbstractHibernateIntegrationTest {

    private static final BigInteger BIGINT_UNSIGNED_MAX = new BigInteger("18446744073709551615");

    private TestHrdbMySqlTypedRowDao dao;
    private WMQueryExecutorImpl queryExecutor;

    @BeforeAll
    static void replaceTheStandInTableWithTheRealMySqlOne() {
        asAnotherClient("DROP TABLE IF EXISTS HRDB_MYSQL_TYPED_ROW");
        asAnotherClient("CREATE TABLE HRDB_MYSQL_TYPED_ROW (ROW_ID INT PRIMARY KEY, FLAG TINYINT(1), "
            + "BIG_COUNT BIGINT UNSIGNED, MADE_YEAR YEAR, OPENS_AT TIME, NOTES LONGTEXT, ATTRIBUTES JSON, "
            + "SIZE_LABEL ENUM('S','M','L'), OPENED_ON DATE, UPDATED_AT DATETIME, "
            + "NAME VARCHAR(50) CHARACTER SET utf8mb4, LEGACY_NAME VARCHAR(50) CHARACTER SET utf8mb3)");
    }

    @AfterAll
    static void deleteCommittedRows() {
        asAnotherClient("DELETE FROM HRDB_MYSQL_TYPED_ROW");
    }

    @BeforeEach
    void createDaoAndExecutorAndClearCommittedRows() throws ReflectiveOperationException {
        // Before the test writes anything in its own transaction, so the delete waits on no lock of it.
        asAnotherClient("DELETE FROM HRDB_MYSQL_TYPED_ROW");
        dao = new TestHrdbMySqlTypedRowDao(hibernateTemplate);
        queryExecutor = new WMQueryExecutorImpl();
        queryExecutor.setTemplate(hibernateTemplate);
        Method init = WMQueryExecutorImpl.class.getDeclaredMethod("init");
        init.setAccessible(true);
        init.invoke(queryExecutor);
    }

    // ---- TINYINT(1): the boolean column of most existing MySQL tables (BOOLEAN is an alias of it) ----

    @Test
    void storedOneAndZeroAreReadAsTrueAndFalse() {
        asAnotherClient("INSERT INTO HRDB_MYSQL_TYPED_ROW (ROW_ID, FLAG) VALUES (1, 1), (2, 0)");

        assertEquals(Boolean.TRUE, dao.findById(1).getFlag());
        assertEquals(Boolean.FALSE, dao.findById(2).getFlag());
    }

    @Test
    void anyStoredNonZeroIsReadAsTrue() {
        // MySQL treats every non-zero TINYINT as true, and so do the apps and scripts sharing the table.
        asAnotherClient("INSERT INTO HRDB_MYSQL_TYPED_ROW (ROW_ID, FLAG) VALUES (1, 2), (2, -1)");

        assertEquals(Boolean.TRUE, dao.findById(1).getFlag());
        assertEquals(Boolean.TRUE, dao.findById(2).getFlag());
    }

    @Test
    void aBooleanIsWrittenAsOneOrZero() {
        dao.create(row(100, r -> r.setFlag(true)));
        dao.create(row(101, r -> r.setFlag(false)));
        flushAndClear();

        assertEquals("1", storedValue(100, "FLAG"));
        assertEquals("0", storedValue(101, "FLAG"));
    }

    @Test
    void aBooleanFilterMatchesTheTinyintRows() {
        asAnotherClient("INSERT INTO HRDB_MYSQL_TYPED_ROW (ROW_ID, FLAG) VALUES (1, 1), (2, 0), (3, 1)");

        assertEquals(2, countMatching(new QueryFilter("flag", true, Type.EQUALS, AttributeType.BOOLEAN)));
        assertEquals(2, dao.count("flag = true"));
    }

    // ---- BIGINT UNSIGNED: up to 18446744073709551615, twice Long.MAX_VALUE ----

    @Test
    void aBigintUnsignedWithinTheLongRangeRoundTrips() {
        dao.create(row(100, r -> r.setBigCount(Long.MAX_VALUE)));
        flushAndClear();

        assertEquals(Long.MAX_VALUE, dao.findById(100).getBigCount());
        assertEquals(String.valueOf(Long.MAX_VALUE), storedValue(100, "BIG_COUNT"));
    }

    @Test
    @Tag("known-bug")
    void aBigintUnsignedAboveTheLongRangeIsReadWithItsValue() {
        // Known bug (Studio): MySQLSqlTypeResolver gives every BIGINT precision 19, so a Long, even when UNSIGNED;
        // reading a value above Long.MAX_VALUE fails with "outside of valid range for type java.lang.Long".
        // An existing row with a value only an unsigned column holds: reading it must not fail nor change it. (Studio
        // gives the column a Long; the value needs a BigInteger.)
        asAnotherClient("INSERT INTO HRDB_MYSQL_TYPED_ROW (ROW_ID, BIG_COUNT) VALUES (1, " + BIGINT_UNSIGNED_MAX + ")");

        HrdbMySqlTypedRow row = dao.findById(1);

        assertEquals(BIGINT_UNSIGNED_MAX, BigInteger.valueOf(row.getBigCount()));
    }

    @Test
    @Tag("known-bug")
    void aNativeQueryReturnsABigintUnsignedAboveTheLongRangeWithItsValue() {
        // Known bug (runtime): a native query types the column from the driver's BIGINT and reads it as a Long, so a
        // value above Long.MAX_VALUE fails; an unsigned BIGINT needs a BigInteger.
        asAnotherClient("INSERT INTO HRDB_MYSQL_TYPED_ROW (ROW_ID, BIG_COUNT) VALUES (1, " + BIGINT_UNSIGNED_MAX + ")");

        Object value = nativeSingleValue("select BIG_COUNT as big_count from HRDB_MYSQL_TYPED_ROW where ROW_ID = 1",
            "big_count");

        assertEquals(BIGINT_UNSIGNED_MAX, new BigInteger(String.valueOf(value)));
    }

    @Test
    void aNativeQueryCastingABigintUnsignedToDecimalReturnsAValueAboveTheLongRange() {
        // The workaround for the known bug above: cast to DECIMAL(20,0) in the query (twenty digits hold the largest
        // unsigned BIGINT), so the column is read as a BigDecimal and not as a Long.
        asAnotherClient("INSERT INTO HRDB_MYSQL_TYPED_ROW (ROW_ID, BIG_COUNT) VALUES (1, " + BIGINT_UNSIGNED_MAX + ")");

        Object value = nativeSingleValue(
            "select CAST(BIG_COUNT AS DECIMAL(20,0)) as big_count from HRDB_MYSQL_TYPED_ROW where ROW_ID = 1",
            "big_count");

        BigDecimal decimal = assertInstanceOf(BigDecimal.class, value);
        assertEquals(BIGINT_UNSIGNED_MAX, decimal.toBigIntegerExact());
    }

    // ---- YEAR: Studio maps it to a number (precision 4) ----

    @Test
    void aYearIsReadAsTheYearNumber() {
        asAnotherClient("INSERT INTO HRDB_MYSQL_TYPED_ROW (ROW_ID, MADE_YEAR) VALUES (1, 2024)");

        assertEquals((short) 2024, dao.findById(1).getMadeYear());
    }

    @Test
    void aYearIsWrittenFromTheYearNumber() {
        dao.create(row(100, r -> r.setMadeYear((short) 2024)));
        flushAndClear();

        assertEquals("2024", storedValue(100, "MADE_YEAR"));
    }

    @Test
    @Tag("known-bug")
    void aNativeQueryReturnsAYearAsTheYearNumber() {
        // Known bug (runtime): the drivers report YEAR as a DATE (Connector/J's yearIsDateType=true), so a native query
        // returns 2024-01-01 as a java.sql.Date.
        // The query's response type has the column as a number, as Studio maps YEAR; a date such as 2024-01-01 is
        // not what the column holds.
        asAnotherClient("INSERT INTO HRDB_MYSQL_TYPED_ROW (ROW_ID, MADE_YEAR) VALUES (1, 2024)");

        Object value = nativeSingleValue("select MADE_YEAR as made_year from HRDB_MYSQL_TYPED_ROW where ROW_ID = 1",
            "made_year");

        assertInstanceOf(Number.class, value, value + " is a " + value.getClass().getName());
        assertEquals(2024, ((Number) value).intValue());
    }

    // ---- TIME: a time of day, with no date and no time zone ----

    @Test
    void aTimeIsWrittenAsTheSameTimeOfDay() {
        dao.create(row(100, r -> r.setOpensAt(Time.valueOf("13:45:30"))));
        flushAndClear();

        assertEquals("13:45:30", storedValue(100, "OPENS_AT"));
        assertEquals(Time.valueOf("13:45:30").toString(), dao.findById(100).getOpensAt().toString());
    }

    @Test
    void aTimeFilterMatchesTheStoredTimeOfDay() {
        asAnotherClient("INSERT INTO HRDB_MYSQL_TYPED_ROW (ROW_ID, OPENS_AT) VALUES (1, '13:45:30'), (2, '09:00:00')");

        assertEquals(1, countMatching(new QueryFilter("opensAt", "13:45:30", Type.EQUALS, AttributeType.TIME)));
    }

    @ParameterizedTest(name = "JVM in {0}")
    @ValueSource(strings = {"UTC", "Asia/Kolkata", "America/New_York"})
    void aStoredTimeIsReadAsTheSameTimeOfDayWhateverTheJvmTimeZone(String jvmZone) {
        asAnotherClient("INSERT INTO HRDB_MYSQL_TYPED_ROW (ROW_ID, OPENS_AT) VALUES (1, '13:45:30')");

        String read = inJvmTimeZone(jvmZone, () -> dao.findById(1).getOpensAt().toString());

        assertEquals("13:45:30", read);
    }

    // ---- LONGTEXT: Studio's TEXT, beyond any VARCHAR ----

    @Test
    void aTextLongerThan64KbRoundTrips() {
        String notes = "x".repeat(70_000) + "end";
        dao.create(row(100, r -> r.setNotes(notes)));
        flushAndClear();

        assertEquals(notes, dao.findById(100).getNotes());
    }

    @Test
    void aContainingFilterFindsTextInALongtextColumn() {
        asAnotherClient("INSERT INTO HRDB_MYSQL_TYPED_ROW (ROW_ID, NOTES) VALUES (1, CONCAT(REPEAT('a', 70000), "
            + "'needle')), (2, 'haystack')");

        assertEquals(1, countMatching(new QueryFilter("notes", "needle", Type.CONTAINING, AttributeType.STRING)));
    }

    @Test
    void aNativeQueryReturnsALongtextAsAString() {
        asAnotherClient("INSERT INTO HRDB_MYSQL_TYPED_ROW (ROW_ID, NOTES) VALUES (1, 'some notes')");

        Object value = nativeSingleValue("select NOTES as notes from HRDB_MYSQL_TYPED_ROW where ROW_ID = 1", "notes");

        assertEquals("some notes", value);
    }

    // ---- JSON ----

    @Test
    void aJsonDocumentRoundTripsThroughAStringField() {
        dao.create(row(100, r -> r.setAttributes("{\"color\": \"red\"}")));
        flushAndClear();

        assertEquals("{\"color\": \"red\"}", dao.findById(100).getAttributes());
    }

    @Test
    void aNativeQueryReturnsAJsonColumnAsItsText() {
        asAnotherClient("INSERT INTO HRDB_MYSQL_TYPED_ROW (ROW_ID, ATTRIBUTES) VALUES (1, '{\"color\": \"red\"}')");

        Object value = nativeSingleValue("select ATTRIBUTES as attributes from HRDB_MYSQL_TYPED_ROW where ROW_ID = 1",
            "attributes");

        assertEquals("{\"color\": \"red\"}", value);
    }

    @Test
    void aNativeQueryCanFilterOnAJsonPath() {
        asAnotherClient("INSERT INTO HRDB_MYSQL_TYPED_ROW (ROW_ID, ATTRIBUTES) VALUES (1, '{\"color\": \"red\"}'), "
            + "(2, '{\"color\": \"blue\"}')");

        Object value = nativeSingleValue("select ROW_ID as row_id from HRDB_MYSQL_TYPED_ROW "
            + "where ATTRIBUTES->>'$.color' = 'blue'", "row_id");

        assertEquals(2, ((Number) value).intValue());
    }

    // ---- ENUM ----

    @Test
    void anEnumColumnRoundTripsAndFiltersAsAString() {
        dao.create(row(100, r -> r.setSizeLabel("M")));
        dao.create(row(101, r -> r.setSizeLabel("L")));
        flushAndClear();

        assertEquals("M", dao.findById(100).getSizeLabel());
        assertEquals(1, countMatching(new QueryFilter("sizeLabel", "L", Type.EQUALS, AttributeType.STRING)));
    }

    // ---- Zero dates: '0000-00-00' in a legacy table, written while sql_mode was not strict ----
    //
    // MySQL 8 refuses a zero date in its default strict mode, but a table filled before, or by a server without
    // NO_ZERO_DATE, holds them. They stand for "no date": the row has to be readable, and the date read as null.

    private static final String LEGACY_SQL_MODE = "SET SESSION sql_mode = ''";

    @Test
    @Tag("known-bug")
    void aRowWithZeroDatesIsReadWithTheDatesAsNull() {
        // Known bug (runtime), MySQL Connector/J only: its default zeroDateTimeBehavior=EXCEPTION fails the read with
        // "Zero date value prohibited"; MariaDB Connector/J reads null. Fix: zeroDateTimeBehavior=CONVERT_TO_NULL.
        asAnotherClient(LEGACY_SQL_MODE, "INSERT INTO HRDB_MYSQL_TYPED_ROW (ROW_ID, NAME, OPENED_ON, UPDATED_AT) "
            + "VALUES (1, 'Alice', '0000-00-00', '0000-00-00 00:00:00')");

        HrdbMySqlTypedRow row = dao.findById(1);

        assertEquals("Alice", row.getName());
        assertNull(row.getOpenedOn());
        assertNull(row.getUpdatedAt());
    }

    @Test
    @Tag("known-bug")
    void aListOverRowsWithZeroDatesReturnsEveryRow() {
        // Known bug (runtime), MySQL Connector/J only: see aRowWithZeroDatesIsReadWithTheDatesAsNull.
        // A grid over the table: one zero date must not fail the whole page.
        asAnotherClient(LEGACY_SQL_MODE, "INSERT INTO HRDB_MYSQL_TYPED_ROW (ROW_ID, NAME, OPENED_ON) "
            + "VALUES (1, 'Alice', '0000-00-00'), (2, 'Bob', '2024-03-15')");

        List<String> names = dao.search(new QueryFilter[0], PageRequest.of(0, 10)).getContent().stream()
            .map(HrdbMySqlTypedRow::getName).sorted().toList();

        assertEquals(List.of("Alice", "Bob"), names);
        assertEquals(java.sql.Date.valueOf("2024-03-15"), dao.findById(2).getOpenedOn());
    }

    @Test
    @Tag("known-bug")
    void aNativeQueryReturnsAZeroDateAsNull() {
        // Known bug (runtime), MySQL Connector/J only: see aRowWithZeroDatesIsReadWithTheDatesAsNull.
        asAnotherClient(LEGACY_SQL_MODE, "INSERT INTO HRDB_MYSQL_TYPED_ROW (ROW_ID, OPENED_ON) VALUES (1, '0000-00-00')");

        assertNull(nativeSingleValue("select OPENED_ON as opened_on from HRDB_MYSQL_TYPED_ROW where ROW_ID = 1",
            "opened_on"));
    }

    // ---- 4-byte characters: emoji and other characters outside the Basic Multilingual Plane ----

    private static final String FOUR_BYTE_TEXT = "Caf\u00e9 \u2615 \ud83d\ude00 \ud842\udfb7";

    @Test
    void aFourByteCharacterRoundTripsInAUtf8mb4Column() {
        dao.create(row(100, r -> r.setName(FOUR_BYTE_TEXT)));
        flushAndClear();

        assertEquals(FOUR_BYTE_TEXT, dao.findById(100).getName());
        assertEquals(FOUR_BYTE_TEXT, storedValue(100, "NAME"));
    }

    @Test
    void aFilterMatchesAValueWithFourByteCharacters() {
        dao.create(row(100, r -> r.setName(FOUR_BYTE_TEXT)));
        dao.create(row(101, r -> r.setName("plain")));
        flushAndClear();

        assertEquals(1, countMatching(new QueryFilter("name", FOUR_BYTE_TEXT, Type.EQUALS, AttributeType.STRING)));
        assertEquals(1, countMatching(new QueryFilter("name", "\ud83d\ude00", Type.CONTAINING, AttributeType.STRING)));
    }

    @Test
    void aNativeQueryReturnsFourByteCharactersUnchanged() {
        dao.create(row(100, r -> r.setName(FOUR_BYTE_TEXT)));
        flushAndClear();

        assertEquals(FOUR_BYTE_TEXT, nativeSingleValue("select NAME as name from HRDB_MYSQL_TYPED_ROW where "
            + "ROW_ID = 100", "name"));
    }

    @Test
    void aFourByteCharacterIsNeverSilentlyChangedInAUtf8mb3Column() {
        // utf8mb3 (an older table's "utf8") cannot hold a 4-byte character. Refusing the write with an error is
        // correct; storing it changed, such as '?' in its place, loses the user's data without telling anyone.
        try {
            dao.create(row(100, r -> r.setLegacyName(FOUR_BYTE_TEXT)));
            flushAndClear();
        } catch (RuntimeException refused) {
            assertTrue(rootMessage(refused).contains("Incorrect string value"), rootMessage(refused));
            return;
        }
        assertEquals(FOUR_BYTE_TEXT, storedValue(100, "LEGACY_NAME"));
    }

    // ---- Export of these columns: the entity's export (WMGenericDaoImpl.export) and a Studio named query's ----

    @Test
    void anEntityExportWritesEachMySqlTypeAsItsValue() {
        dao.create(row(100, r -> {
            r.setFlag(true);
            r.setMadeYear((short) 2024);
            r.setOpensAt(Time.valueOf("13:45:30"));
            r.setAttributes("{\"color\": \"red\"}");
            r.setSizeLabel("M");
            r.setName(FOUR_BYTE_TEXT);
        }));
        flushAndClear();

        List<String> lines = entityCsv("rowId", "flag", "madeYear", "opensAt", "attributes", "sizeLabel", "name");

        assertEquals("100,true,2024,13:45:30,\"{\"\"color\"\": \"\"red\"\"}\",M," + FOUR_BYTE_TEXT, lines.get(1));
    }

    @Test
    @Tag("known-bug")
    void anEntityExportWritesAZeroDateAsAnEmptyCell() {
        // Known bug (runtime), MySQL Connector/J only: see aRowWithZeroDatesIsReadWithTheDatesAsNull.
        asAnotherClient(LEGACY_SQL_MODE, "INSERT INTO HRDB_MYSQL_TYPED_ROW (ROW_ID, NAME, OPENED_ON) "
            + "VALUES (1, 'Alice', '0000-00-00')");

        List<String> lines = entityCsv("rowId", "name", "openedOn");

        assertEquals("1,Alice,", lines.get(1));
    }

    @Test
    void anExcelEntityExportWritesAYearAsANumberCell() throws Exception {
        dao.create(row(100, r -> r.setMadeYear((short) 2024)));
        flushAndClear();
        DataExportOptions options = new DataExportOptions(ExportType.EXCEL, 10, "rowId = 100");
        options.setFields(fields("madeYear"));
        ByteArrayOutputStream out = new ByteArrayOutputStream();

        dao.export(options, PageRequest.of(0, 10), out);

        try (Workbook workbook = WorkbookFactory.create(new ByteArrayInputStream(out.toByteArray()))) {
            Cell cell = workbook.getSheetAt(0).getRow(1).getCell(0);
            assertEquals(CellType.NUMERIC, cell.getCellType());
            assertEquals(2024d, cell.getNumericCellValue());
        }
    }

    @Test
    @Tag("known-bug")
    void aStudioNamedQueryReturnsEachMySqlTypeAsItsValue() {
        // Known bug (runtime): SessionBackedQueryProvider takes its sorted path for any Pageable (an unsorted one
        // included) and rebuilds the native query from its SQL, dropping the <return-scalar> types, so YEAR comes back
        // as a java.sql.Date and setting madeYear fails with "argument type mismatch".
        // As the generated query service calls it: the response type has each column as Studio maps it.
        asAnotherClient("INSERT INTO HRDB_MYSQL_TYPED_ROW (ROW_ID, FLAG, MADE_YEAR, OPENS_AT, ATTRIBUTES, NAME, "
            + "OPENED_ON) VALUES (1, 1, 2024, '13:45:30', '{\"color\": \"red\"}', 'Alice', '2024-03-15')");

        MySqlTypedRowsResponse row = queryExecutor.executeNamedQuery(new QueryProcedureInput<>("mysqlTypedRows",
            Map.of(), MySqlTypedRowsResponse.class), PageRequest.of(0, 10)).getContent().get(0);

        assertEquals(1, row.getRowId());
        assertEquals(Boolean.TRUE, row.getFlag());
        assertEquals((short) 2024, row.getMadeYear());
        assertEquals("13:45:30", row.getOpensAt().toString());
        assertEquals("{\"color\": \"red\"}", row.getAttributes());
        assertEquals(java.sql.Date.valueOf("2024-03-15"), row.getOpenedOn());
    }

    @Test
    @Tag("known-bug")
    void aStudioNamedQueryExportWritesEachMySqlTypeAsItsValue() {
        // Known bug (runtime): the YEAR type mismatch of aStudioNamedQueryReturnsEachMySqlTypeAsItsValue, and with
        // MySQL Connector/J also the zero date of aRowWithZeroDatesIsReadWithTheDatesAsNull.
        asAnotherClient(LEGACY_SQL_MODE, "INSERT INTO HRDB_MYSQL_TYPED_ROW (ROW_ID, FLAG, MADE_YEAR, OPENS_AT, "
            + "ATTRIBUTES, NAME, OPENED_ON) VALUES (1, 1, 2024, '13:45:30', '{\"color\": \"red\"}', '"
            + FOUR_BYTE_TEXT + "', '0000-00-00')");
        ExportOptions options = new ExportOptions(ExportType.CSV, 10);
        options.setFields(fields("rowId", "flag", "madeYear", "opensAt", "attributes", "name", "openedOn"));
        ByteArrayOutputStream out = new ByteArrayOutputStream();

        queryExecutor.exportNamedQueryData(new QueryProcedureInput<>("mysqlTypedRows", Map.of(),
            MySqlTypedRowsResponse.class), options, PageRequest.of(0, 10), out);

        List<String> lines = List.of(out.toString(StandardCharsets.UTF_8).split("\r?\n"));
        assertEquals("1,true,2024,13:45:30,\"{\"\"color\"\": \"\"red\"\"}\"," + FOUR_BYTE_TEXT + ",", lines.get(1));
    }

    /** The generated response type of mysqlTypedRows: each column as Studio maps it for MySQL. */
    public static class MySqlTypedRowsResponse {
        private Integer rowId;
        private Boolean flag;
        private Short madeYear;
        private Time opensAt;
        private String attributes;
        private String name;
        private java.sql.Date openedOn;

        public Integer getRowId() {
            return rowId;
        }

        public void setRowId(Integer rowId) {
            this.rowId = rowId;
        }

        public Boolean getFlag() {
            return flag;
        }

        public void setFlag(Boolean flag) {
            this.flag = flag;
        }

        public Short getMadeYear() {
            return madeYear;
        }

        public void setMadeYear(Short madeYear) {
            this.madeYear = madeYear;
        }

        public Time getOpensAt() {
            return opensAt;
        }

        public void setOpensAt(Time opensAt) {
            this.opensAt = opensAt;
        }

        public String getAttributes() {
            return attributes;
        }

        public void setAttributes(String attributes) {
            this.attributes = attributes;
        }

        public String getName() {
            return name;
        }

        public void setName(String name) {
            this.name = name;
        }

        public java.sql.Date getOpenedOn() {
            return openedOn;
        }

        public void setOpenedOn(java.sql.Date openedOn) {
            this.openedOn = openedOn;
        }
    }

    // ---- helpers ----

    private static HrdbMySqlTypedRow row(int id, java.util.function.Consumer<HrdbMySqlTypedRow> values) {
        HrdbMySqlTypedRow row = new HrdbMySqlTypedRow();
        row.setRowId(id);
        values.accept(row);
        return row;
    }

    private long countMatching(QueryFilter filter) {
        return dao.search(new QueryFilter[]{filter}, PageRequest.of(0, 10)).getTotalElements();
    }

    private Object nativeSingleValue(String sql, String column) {
        RuntimeQuery query = new RuntimeQuery(sql, true, QueryType.SELECT, List.of());
        List<Object> rows = queryExecutor.executeRuntimeQuery(query, PageRequest.of(0, 10)).getContent();
        assertEquals(1, rows.size(), String.valueOf(rows));
        return ((Map<?, ?>) rows.get(0)).get(column);
    }

    /** The column's value as MySQL holds it, read as text with plain SQL on the test's own connection. */
    private static String storedValue(int rowId, String column) {
        String[] value = new String[1];
        currentSession().doWork(connection -> {
            try (Statement statement = connection.createStatement();
                 ResultSet resultSet = statement.executeQuery("select CAST(" + column + " AS CHAR) from "
                     + "HRDB_MYSQL_TYPED_ROW where ROW_ID = " + rowId)) {
                resultSet.next();
                value[0] = resultSet.getString(1);
            }
        });
        return value[0];
    }

    /** Runs the statements as another client of the database, in order, on its own auto-committed connection. */
    private static void asAnotherClient(String... statements) {
        try (Connection connection = sessionFactory.getServiceRegistry().requireService(ConnectionProvider.class)
                .getConnection();
             Statement statement = connection.createStatement()) {
            connection.setAutoCommit(true);
            for (String sql : statements) {
                statement.execute(sql);
            }
        } catch (SQLException e) {
            throw new IllegalStateException(String.join("; ", statements), e);
        }
    }

    private List<String> entityCsv(String... fieldNames) {
        DataExportOptions options = new DataExportOptions(ExportType.CSV, 10, null);
        options.setFields(fields(fieldNames));
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        dao.export(options, PageRequest.of(0, 10), out);
        return List.of(out.toString(StandardCharsets.UTF_8).split("\\r?\\n"));
    }

    private static List<FieldInfo> fields(String... names) {
        List<FieldInfo> fields = new ArrayList<>();
        for (String name : names) {
            fields.add(new FieldInfo(name));
        }
        return fields;
    }

    private static String rootMessage(Throwable thrown) {
        Throwable root = thrown;
        while (root.getCause() != null) {
            root = root.getCause();
        }
        return String.valueOf(root.getMessage());
    }

    /**
     * Runs {@code body} as an app whose JVM is in {@code zone}, in a transaction of its own: a new transaction opens a
     * new connection (the test DataSource does not pool), which the driver sets up in that zone.
     */
    private <T> T inJvmTimeZone(String zone, java.util.function.Supplier<T> body) {
        transactionManager.rollback(transactionStatus);
        TimeZone original = TimeZone.getDefault();
        TimeZone.setDefault(TimeZone.getTimeZone(zone));
        try {
            transactionStatus = transactionManager.getTransaction(new DefaultTransactionDefinition());
            return body.get();
        } finally {
            transactionManager.rollback(transactionStatus);
            TimeZone.setDefault(original);
            transactionStatus = transactionManager.getTransaction(new DefaultTransactionDefinition());
        }
    }
}
