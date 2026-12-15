/*******************************************************************************
 * Copyright (C) 2022-2023 WaveMaker, Inc.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 ******************************************************************************/
package com.wavemaker.runtime.data.dao.query.types;

import java.io.IOException;
import java.io.InputStream;
import java.io.StringReader;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Function;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;
import org.xml.sax.InputSource;
import org.xml.sax.SAXException;

/**
 * The declared parameter types of the native named queries ({@code <sql-query>}) in hbm.xml query files, by query
 * name and parameter name. Hibernate 7 reads the {@code <query-param>} types of a native query when it boots, but
 * its named native query memento keeps none, so they are read here from the same files. (Hibernate 5 kept them.)
 *
 * <p>A file that is missing or cannot be read is skipped with a warning: its native queries then bind each value by
 * the type Hibernate infers from it, as when no type is declared.
 */
final class NativeQueryParameterTypes {

    private static final Logger logger = LoggerFactory.getLogger(NativeQueryParameterTypes.class);

    private NativeQueryParameterTypes() {
    }

    /**
     * @param hbmXmlFiles    the value of {@code hibernate.hbm_xml_files}: resource names separated by commas or white
     *                       space; may be null
     * @param resourceLookup opens a resource by name, or returns null when there is none
     * @return query name to (parameter name to declared type name), never null
     */
    static Map<String, Map<String, String>> read(String hbmXmlFiles, Function<String, InputStream> resourceLookup) {
        if (hbmXmlFiles == null || hbmXmlFiles.isBlank()) {
            return Collections.emptyMap();
        }
        Map<String, Map<String, String>> types = new HashMap<>();
        for (String resource : hbmXmlFiles.trim().split("[\\s,]+")) {
            try (InputStream stream = resourceLookup.apply(resource)) {
                if (stream == null) {
                    continue;
                }
                types.putAll(read(stream));
            } catch (IOException | SAXException | ParserConfigurationException | RuntimeException e) {
                logger.warn("Could not read the native query parameter types of {}; their values are bound by their own type", resource, e);
            }
        }
        return types;
    }

    static Map<String, Map<String, String>> read(InputStream stream)
        throws ParserConfigurationException, IOException, SAXException {
        Document document = newDocumentBuilder().parse(stream);
        Map<String, Map<String, String>> types = new HashMap<>();
        NodeList queries = document.getElementsByTagName("sql-query");
        for (int i = 0; i < queries.getLength(); i++) {
            Element query = (Element) queries.item(i);
            Map<String, String> parameters = new LinkedHashMap<>();
            NodeList params = query.getElementsByTagName("query-param");
            for (int j = 0; j < params.getLength(); j++) {
                Element param = (Element) params.item(j);
                String name = param.getAttribute("name");
                String type = param.getAttribute("type");
                if (!name.isEmpty() && !type.isEmpty()) {
                    parameters.put(name, type);
                }
            }
            types.put(query.getAttribute("name"), parameters);
        }
        return types;
    }

    private static DocumentBuilder newDocumentBuilder() throws ParserConfigurationException {
        // The files carry a DOCTYPE naming Hibernate's DTD, so DOCTYPEs cannot be refused; instead nothing external
        // is ever loaded: no DTD, no external entity, no XInclude. The JDK's own parser, not whichever one the app's
        // classpath provides (Apache Xerces, for one, rejects ACCESS_EXTERNAL_DTD), so these settings always apply.
        DocumentBuilderFactory factory = DocumentBuilderFactory.newDefaultInstance();
        factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
        factory.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false);
        factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
        factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
        factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
        factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
        factory.setXIncludeAware(false);
        factory.setExpandEntityReferences(false);
        factory.setValidating(false);
        factory.setNamespaceAware(false);
        DocumentBuilder builder = factory.newDocumentBuilder();
        builder.setEntityResolver((publicId, systemId) -> new InputSource(new StringReader("")));
        return builder;
    }
}
