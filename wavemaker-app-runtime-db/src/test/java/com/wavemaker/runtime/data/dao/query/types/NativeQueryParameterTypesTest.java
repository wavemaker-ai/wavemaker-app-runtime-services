/*******************************************************************************
 * Copyright (C) 2025-2026 WaveMaker, Inc. All Rights Reserved.
 *
 * This software is the confidential and proprietary information of WaveMaker, Inc.
 * You shall not disclose such Confidential Information and shall use it only in accordance with the
 * terms of the source code license agreement you entered into with WaveMaker, Inc.
 ******************************************************************************/
package com.wavemaker.runtime.data.dao.query.types;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Function;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NativeQueryParameterTypesTest {

    // The DOCTYPE Studio's queries.hbm.ftl writes; the reader must not download the DTD it names.
    private static final String DOCTYPE = "<!DOCTYPE hibernate-mapping PUBLIC \"-//Hibernate/Hibernate Mapping DTD 3.0//EN\""
        + " \"http://www.hibernate.org/dtd/hibernate-mapping-3.0.dtd\">";

    private static final String STUDIO_FILE = "<?xml version=\"1.0\" encoding=\"utf-8\"?>" + DOCTYPE
        + "<hibernate-mapping>"
        + "  <sql-query name=\"nativeInsert\"><![CDATA[insert into T (id, d) values (:id, :d)]]>"
        + "    <query-param name=\"id\" type=\"java.lang.Long\"/>"
        + "    <query-param name=\"d\" type=\"java.sql.Date\"/>"
        + "  </sql-query>"
        + "  <sql-query name=\"nativeInsert__count\"><![CDATA[select count(*) from T where d = :d]]>"
        + "    <query-param name=\"d\" type=\"java.sql.Date\"/>"
        + "  </sql-query>"
        + "  <sql-query name=\"nativeForCurrentUser\"><![CDATA[insert into T (name) values (:SERVER__user_name__name)]]>"
        + "    <query-param name=\"SERVER__user_name__name\" type=\"java.lang.String\"/>"
        + "  </sql-query>"
        + "  <sql-query name=\"nativeWithoutParams\"><![CDATA[delete from T]]></sql-query>"
        + "  <query name=\"hqlQuery\"><![CDATA[from T where id = :id]]>"
        + "    <query-param name=\"id\" type=\"java.lang.Long\"/>"
        + "  </query>"
        + "</hibernate-mapping>";

    private static Function<String, InputStream> resources(Map<String, String> files) {
        return name -> files.containsKey(name)
            ? new ByteArrayInputStream(files.get(name).getBytes(StandardCharsets.UTF_8))
            : null;
    }

    private static Map<String, Map<String, String>> readOne(String xml) {
        return NativeQueryParameterTypes.read("svc-queries.hbm.xml", resources(Map.of("svc-queries.hbm.xml", xml)));
    }

    @Test
    void readsTheDeclaredTypesOfEveryNativeQueryIncludingItsCountQuery() {
        Map<String, Map<String, String>> types = readOne(STUDIO_FILE);

        assertEquals(Map.of("id", "java.lang.Long", "d", "java.sql.Date"), types.get("nativeInsert"));
        assertEquals(Map.of("d", "java.sql.Date"), types.get("nativeInsert__count"));
        assertEquals(Map.of(), types.get("nativeWithoutParams"));
    }

    @Test
    void keepsTheRenamedNameOfAServerVariableParameter() {
        assertEquals(Map.of("SERVER__user_name__name", "java.lang.String"),
            readOne(STUDIO_FILE).get("nativeForCurrentUser"));
    }

    @Test
    void leavesHqlQueriesToHibernate() {
        assertFalse(readOne(STUDIO_FILE).containsKey("hqlQuery"));
    }

    @Test
    void readsEveryFileOfACommaOrSpaceSeparatedListAndSkipsAMissingOne() {
        Map<String, String> files = new HashMap<>();
        files.put("a.hbm.xml", "<hibernate-mapping><sql-query name=\"qa\">select 1"
            + "<query-param name=\"p\" type=\"java.lang.Integer\"/></sql-query></hibernate-mapping>");
        files.put("b.hbm.xml", "<hibernate-mapping><sql-query name=\"qb\">select 1"
            + "<query-param name=\"p\" type=\"java.lang.String\"/></sql-query></hibernate-mapping>");

        Map<String, Map<String, String>> types =
            NativeQueryParameterTypes.read(" a.hbm.xml, missing.hbm.xml\n b.hbm.xml ", resources(files));

        assertEquals(Map.of("p", "java.lang.Integer"), types.get("qa"));
        assertEquals(Map.of("p", "java.lang.String"), types.get("qb"));
    }

    @Test
    void noFilesGiveNoTypes() {
        assertTrue(NativeQueryParameterTypes.read(null, name -> null).isEmpty());
        assertTrue(NativeQueryParameterTypes.read("  ", name -> null).isEmpty());
        // A data service without named queries has no query file on the classpath.
        assertTrue(NativeQueryParameterTypes.read("svc-queries.hbm.xml", name -> null).isEmpty());
    }

    @Test
    void aFileThatCannotBeParsedIsSkippedAndTheOthersAreStillRead() {
        Map<String, String> files = new HashMap<>();
        files.put("broken.hbm.xml", "<hibernate-mapping><sql-query name=\"q\">");
        files.put("good.hbm.xml", "<hibernate-mapping><sql-query name=\"qg\">select 1"
            + "<query-param name=\"p\" type=\"java.lang.Long\"/></sql-query></hibernate-mapping>");

        Map<String, Map<String, String>> types =
            NativeQueryParameterTypes.read("broken.hbm.xml,good.hbm.xml", resources(files));

        assertFalse(types.containsKey("q"));
        assertEquals(Map.of("p", "java.lang.Long"), types.get("qg"));
    }

    @Test
    void anUnknownTypeNameIsKeptAsWrittenForTheResolverToSkip() {
        // SessionBackedParameterResolver resolves each name through HibernateUtils.findType and drops a name it cannot
        // resolve, so the value is then bound by its own type, as with no declaration.
        assertEquals(Map.of("p", "com.example.NoSuchType"), readOne("<hibernate-mapping><sql-query name=\"q\">select 1"
            + "<query-param name=\"p\" type=\"com.example.NoSuchType\"/></sql-query></hibernate-mapping>").get("q"));
    }

    @Test
    void theDtdNamedInTheDoctypeIsNotDownloaded() throws Exception {
        // Port 1 on the loopback refuses connections: parsing fails if the reader tries to fetch the DTD.
        String xml = "<!DOCTYPE hibernate-mapping SYSTEM \"http://127.0.0.1:1/hibernate-mapping-3.0.dtd\">"
            + "<hibernate-mapping><sql-query name=\"q\">select 1"
            + "<query-param name=\"p\" type=\"java.lang.Long\"/></sql-query></hibernate-mapping>";

        Map<String, Map<String, String>> types =
            NativeQueryParameterTypes.read(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)));

        assertEquals(Map.of("p", "java.lang.Long"), types.get("q"));
    }

    @Test
    void anExternalEntityIsNotExpanded(@TempDir Path dir) throws Exception {
        Path secret = dir.resolve("secret.txt");
        Files.writeString(secret, "TOP-SECRET");
        String xml = "<!DOCTYPE hibernate-mapping [<!ENTITY x SYSTEM \"" + secret.toUri() + "\">]>"
            + "<hibernate-mapping><sql-query name=\"q\">select 1"
            + "<query-param name=\"p\" type=\"&x;\"/></sql-query></hibernate-mapping>";

        Map<String, Map<String, String>> types = readOne(xml);

        assertFalse(types.toString().contains("TOP-SECRET"), types.toString());
    }
}
