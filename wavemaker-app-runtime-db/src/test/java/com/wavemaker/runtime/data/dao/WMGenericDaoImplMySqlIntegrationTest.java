/*******************************************************************************
 * Copyright (C) 2025-2026 WaveMaker, Inc. All Rights Reserved.
 *
 * This software is the confidential and proprietary information of WaveMaker, Inc.
 * You shall not disclose such Confidential Information and shall use it only in accordance with the
 * terms of the source code license agreement you entered into with WaveMaker, Inc.
 ******************************************************************************/
package com.wavemaker.runtime.data.dao;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TimeZone;

import org.hibernate.engine.jdbc.connections.spi.ConnectionProvider;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.transaction.support.DefaultTransactionDefinition;

import com.wavemaker.runtime.data.expression.AttributeType;
import com.wavemaker.runtime.data.expression.QueryFilter;
import com.wavemaker.runtime.data.expression.Type;
import com.wavemaker.runtime.data.support.AbstractHibernateIntegrationTest;
import com.wavemaker.runtime.data.support.TestEmployeeDao;
import com.wavemaker.runtime.data.support.TestHrdbTimestampEventDao;
import com.wavemaker.runtime.data.support.TestTypedRecordDao;
import com.wavemaker.runtime.data.support.entity.Employee;
import com.wavemaker.runtime.data.support.entity.HrdbTimestampEvent;
import com.wavemaker.runtime.data.support.entity.TypedRecord;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link WMGenericDaoImpl} behaviour that only MySQL has, run only with {@code -Dwm.test.db=mysql}. The shared DAO
 * tests check what every database does the same way; these check what MySQL and Hibernate's MySQLDialect (the one a
 * MySQL app runs on, see AbstractHibernateIntegrationTest) change: the column types hbm2ddl creates, the date-time
 * range and precision, the default collation, LIMIT paging and the time-zone conversion of TIMESTAMP columns.
 */
@EnabledIfSystemProperty(named = "wm.test.db", matches = "mysql")
class WMGenericDaoImplMySqlIntegrationTest extends AbstractHibernateIntegrationTest {

    private TestEmployeeDao employeeDao;
    private TestTypedRecordDao typedRecordDao;
    private TestHrdbTimestampEventDao timestampEventDao;

    @BeforeEach
    void createDaos() {
        employeeDao = new TestEmployeeDao(hibernateTemplate);
        typedRecordDao = new TestTypedRecordDao(hibernateTemplate);
        timestampEventDao = new TestHrdbTimestampEventDao(hibernateTemplate);
    }

    @AfterEach
    void deleteCommittedTimestampEvents() {
        // The time-zone tests commit, so other clients can see their rows; the test transaction cannot roll them back.
        asAnotherClient(null, "delete from HRDB_TIMESTAMP_EVENT");
    }

    private static Map<String, String> columnTypes(String table) {
        Map<String, String> types = new LinkedHashMap<>();
        currentSession().doWork(connection -> {
            try (Statement statement = connection.createStatement();
                 ResultSet resultSet = statement.executeQuery("select COLUMN_NAME, COLUMN_TYPE from "
                     + "information_schema.COLUMNS where TABLE_SCHEMA = database() and TABLE_NAME = '" + table
                     + "' order by ORDINAL_POSITION")) {
                while (resultSet.next()) {
                    types.put(resultSet.getString(1), resultSet.getString(2));
                }
            }
        });
        return types;
    }

    private void employee(String name) {
        Employee employee = new Employee();
        employee.setName(name);
        employee.setActive(true);
        employee.setSalary(new BigDecimal("1000"));
        hibernateTemplate.save(employee);
    }

    private List<String> namesMatching(String name) {
        QueryFilter filter = new QueryFilter("name", name, Type.EQUALS, AttributeType.STRING);
        Page<Employee> page = employeeDao.search(new QueryFilter[]{filter}, PageRequest.of(0, 20));
        return page.getContent().stream().map(Employee::getName).sorted().toList();
    }

    @Test
    void hbm2ddlCreatesTheMySqlColumnTypesForEachJavaType() {
        Map<String, String> expected = new LinkedHashMap<>();
        expected.put("amount", "decimal(12,2)");
        expected.put("day", "date");
        // A Boolean is a bit(1), not MySQL's BOOLEAN (tinyint(1)).
        expected.put("flag", "bit(1)");
        expected.put("initial", "varchar(1)");
        expected.put("ordinalStatus", "tinyint");
        expected.put("ratio", "double");
        expected.put("smallNumber", "smallint");
        expected.put("version", "int");
        expected.put("wholeNumber", "int");
        expected.put("id", "bigint");
        // datetime(6): microseconds and years up to 9999, with no time-zone conversion. (WaveMaker's own MySQLDialect,
        // which older apps may name, makes these "timestamp": whole seconds, 1970-2038, converted to UTC.)
        expected.put("moment", "datetime(6)");
        expected.put("stamp", "datetime(6)");
        expected.put("text", "varchar(255)");
        // @Lob byte[] is a longblob (up to 4 GB), not a blob (64 KB).
        expected.put("payload", "longblob");
        // EnumType.STRING is a native MySQL enum of the constant names.
        expected.put("status", "enum('DRAFT','PUBLISHED')");

        assertEquals(expected, columnTypes("TypedRecord"));
    }

    @Test
    void aDateTimeAfter2038KeepsItsMicroseconds() {
        // A MySQL timestamp column would reject 2040 and drop the fraction; datetime(6) keeps both.
        LocalDateTime moment = LocalDateTime.of(2040, 1, 1, 12, 30, 45, 123_456_000);
        TypedRecord record = new TypedRecord();
        record.setMoment(moment);
        TypedRecord created = typedRecordDao.create(record);
        flushAndClear();

        assertEquals(moment, typedRecordDao.findById(created.getId()).getMoment());
    }

    @Test
    void aStringEqualsSearchIgnoresCaseAndAccentsUnderMySqlsDefaultCollation() {
        // MySQL 8's default collation, utf8mb4_0900_ai_ci, is accent- and case-insensitive, so an EQUALS filter
        // matches rows that HSQLDB and Postgres would not.
        employee("Alice");
        employee("José");
        employee("Bob");
        flushAndClear();

        assertEquals(List.of("Alice"), namesMatching("alice"));
        assertEquals(List.of("José"), namesMatching("jose"));
    }

    /*
     * M2: MySQL converts a TIMESTAMP column's value from the session time zone to UTC on write, and back on read, and
     * the session time zone is the server's unless the connection sets one. Every other test writes and reads on the
     * same connection, so the conversion cancels out. These write on one side and read on the other, with the app's
     * JVM in a different time zone each time (the container's MySQL runs in UTC). What they pin, with Connector/J's
     * defaults and Hibernate 7: the app reads and writes the wall-clock time as a session in the server's time zone
     * sees it, whatever the JVM's time zone; a client whose session has another time zone sees it shifted.
     */

    private static final LocalDateTime TEN_AM = LocalDateTime.of(2024, 6, 1, 10, 0);

    @ParameterizedTest(name = "JVM in {0}")
    @ValueSource(strings = {"UTC", "Asia/Kolkata", "America/New_York"})
    void aTimestampWrittenByAnotherClientIsReadAndFilteredWithTheSameWallClockWhateverTheJvmTimeZone(String jvmZone) {
        asAnotherClient(null, "insert into HRDB_TIMESTAMP_EVENT (EVENT_ID, OCCURRED_AT, OCCURRED_AT_LOCAL) "
            + "values (1, '2024-06-01 10:00:00', '2024-06-01 10:00:00')");

        inJvmTimeZone(jvmZone, () -> {
            HrdbTimestampEvent event = timestampEventDao.findById(1);
            assertEquals(TEN_AM, event.getOccurredAt().toLocalDateTime());
            assertEquals(TEN_AM, event.getOccurredAtLocal());

            // The filters a page sends back for these values: a Timestamp as epoch millis, a LocalDateTime as text.
            assertEquals(1, countMatching(new QueryFilter("occurredAt", event.getOccurredAt().getTime(), Type.EQUALS,
                AttributeType.TIMESTAMP)));
            assertEquals(1, countMatching(new QueryFilter("occurredAtLocal", "2024-06-01T10:00:00", Type.EQUALS,
                AttributeType.DATETIME)));
        });
    }

    @ParameterizedTest(name = "JVM in {0}")
    @ValueSource(strings = {"UTC", "Asia/Kolkata", "America/New_York"})
    void aTimestampWrittenByTheAppIsSeenUnshiftedOnlyByAClientInTheServersTimeZone(String jvmZone) {
        inJvmTimeZone(jvmZone, () -> {
            HrdbTimestampEvent event = new HrdbTimestampEvent();
            event.setEventId(1);
            event.setOccurredAt(java.sql.Timestamp.valueOf(TEN_AM));
            event.setOccurredAtLocal(TEN_AM);
            timestampEventDao.create(event);
            flushAndClear();
        });

        String select = "select OCCURRED_AT, OCCURRED_AT_LOCAL from HRDB_TIMESTAMP_EVENT where EVENT_ID = 1";
        assertEquals(List.of("2024-06-01 10:00:00", "2024-06-01 10:00:00"), asAnotherClient(null, select));
        // Stored as 10:00 UTC, so a session at UTC+05:30 reads 15:30.
        assertEquals(List.of("2024-06-01 15:30:00", "2024-06-01 15:30:00"), asAnotherClient("+05:30", select));
    }

    private long countMatching(QueryFilter filter) {
        return timestampEventDao.search(new QueryFilter[]{filter}, PageRequest.of(0, 10)).getTotalElements();
    }

    /**
     * Runs {@code body} as an app whose JVM is in {@code zone}, in a transaction of its own that it commits. The new
     * transaction opens a new connection (the test DataSource does not pool), which the driver sets up in that zone.
     */
    private void inJvmTimeZone(String zone, Runnable body) {
        transactionManager.rollback(transactionStatus);
        TimeZone original = TimeZone.getDefault();
        TimeZone.setDefault(TimeZone.getTimeZone(zone));
        try {
            transactionStatus = transactionManager.getTransaction(new DefaultTransactionDefinition());
            body.run();
            transactionManager.commit(transactionStatus);
        } finally {
            if (!transactionStatus.isCompleted()) {
                transactionManager.rollback(transactionStatus);
            }
            TimeZone.setDefault(original);
            transactionStatus = transactionManager.getTransaction(new DefaultTransactionDefinition());
        }
    }

    /**
     * Runs {@code sql} as another client of the same database (a SQL script, an ETL job): its own auto-committed
     * connection, in the session time zone given, or the server's when null. Returns the first row's columns as text.
     */
    private static List<String> asAnotherClient(String sessionTimeZone, String sql) {
        try (Connection connection = sessionFactory.getServiceRegistry().requireService(ConnectionProvider.class)
                .getConnection();
             Statement statement = connection.createStatement()) {
            connection.setAutoCommit(true);
            if (sessionTimeZone != null) {
                statement.execute("SET time_zone = '" + sessionTimeZone + "'");
            }
            List<String> row = new ArrayList<>();
            if (statement.execute(sql)) {
                try (ResultSet resultSet = statement.getResultSet()) {
                    if (resultSet.next()) {
                        for (int i = 1; i <= resultSet.getMetaData().getColumnCount(); i++) {
                            row.add(resultSet.getString(i));
                        }
                    }
                }
            }
            return row;
        } catch (SQLException e) {
            throw new IllegalStateException(sql, e);
        }
    }

    @Test
    void aLobLargerThan64KbRoundTrips() {
        byte[] payload = new byte[100_000];
        Arrays.fill(payload, (byte) 7);
        TypedRecord record = new TypedRecord();
        record.setPayload(payload);
        TypedRecord created = typedRecordDao.create(record);
        flushAndClear();

        assertArrayEquals(payload, typedRecordDao.findById(created.getId()).getPayload());
    }

    @Test
    void aPagedSearchIsLimitedInSqlWithLimit() {
        // MySQL has no OFFSET ... FETCH; the page has to become a LIMIT clause.
        for (int i = 0; i < 5; i++) {
            employee("Employee " + i);
        }
        flushAndClear();
        sqlRecorder.clear();

        Page<Employee> page = employeeDao.search(new QueryFilter[0], PageRequest.of(1, 2));

        assertEquals(5, page.getTotalElements());
        assertEquals(2, page.getContent().size());
        assertTrue(sqlRecorder.statements().stream().anyMatch(sql -> sql.contains(" limit ")),
            String.valueOf(sqlRecorder.statements()));
    }
}
