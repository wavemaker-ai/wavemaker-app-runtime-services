/*******************************************************************************
 * Copyright (C) 2025-2026 WaveMaker, Inc. All Rights Reserved.
 *
 * This software is the confidential and proprietary information of WaveMaker, Inc.
 * You shall not disclose such Confidential Information and shall use it only in accordance with the
 * terms of the source code license agreement you entered into with WaveMaker, Inc.
 ******************************************************************************/
package com.wavemaker.runtime.data.controller;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.context.support.StaticApplicationContext;
import org.springframework.data.web.PageableHandlerMethodArgumentResolver;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.servlet.ModelAndView;

import com.wavemaker.commons.MessageResource;
import com.wavemaker.runtime.commons.WMAppContext;
import com.wavemaker.runtime.commons.util.MultipartConstants;
import com.wavemaker.runtime.data.dao.query.WMQueryExecutorImpl;
import com.wavemaker.runtime.data.exception.resolver.DbExceptionResolver;
import com.wavemaker.runtime.data.service.QueryDesignServiceImpl;
import com.wavemaker.runtime.data.support.AbstractHibernateIntegrationTest;
import com.wavemaker.runtime.data.support.TestReflectionUtils;
import com.wavemaker.runtime.exception.resolver.ErrorResolution;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * Covers "design-query-http-endpoint" from the runtime-db use-case spec with HTTP requests: the mappings of
 * {@link QueryTestRunController}, the reading of the request, the real {@link QueryDesignServiceImpl} against the
 * test database, and what {@link DbExceptionResolver} decides for a failure.
 *
 * <p>The resolver of runtime-core, which writes the error JSON of an app, is not on the classpath of this module.
 * A resolver of this test writes the status, message key and arguments of the decision instead.
 *
 * <p>The JSON of a successful response is written by the default message converters of Spring here, not by the
 * ones a generated app configures, so only its main fields are checked.
 */
class QueryTestRunControllerHttpIntegrationTest extends AbstractHibernateIntegrationTest {

    private static final String SERVICE_ID = "test";

    private static MockMvc mockMvc;

    @BeforeAll
    static void wireTheControllerWithRealCollaborators() throws Exception {
        Constructor<WMAppContext> constructor = WMAppContext.class.getDeclaredConstructor();
        constructor.setAccessible(true);
        if (WMAppContext.getInstance() == null) {
            constructor.newInstance();
        }

        WMQueryExecutorImpl queryExecutor = new WMQueryExecutorImpl();
        queryExecutor.setTemplate(hibernateTemplate);
        Method init = WMQueryExecutorImpl.class.getDeclaredMethod("init");
        init.setAccessible(true);
        init.invoke(queryExecutor);

        StaticApplicationContext context = new StaticApplicationContext();
        context.getDefaultListableBeanFactory().registerSingleton(SERVICE_ID + "TransactionManager", transactionManager);
        context.getDefaultListableBeanFactory().registerSingleton(SERVICE_ID + "WMQueryExecutor", queryExecutor);
        context.getDefaultListableBeanFactory().registerSingleton(SERVICE_ID + "SessionFactory", sessionFactory);

        WMAppContext.getInstance().setApplicationContext(context);

        QueryTestRunController controller = new QueryTestRunController();
        TestReflectionUtils.setField(controller, "queryDesignService", new QueryDesignServiceImpl());

        mockMvc = MockMvcBuilders.standaloneSetup(controller)
            .setCustomArgumentResolvers(new PageableHandlerMethodArgumentResolver())
            .setHandlerExceptionResolvers(QueryTestRunControllerHttpIntegrationTest::writeTheResolution)
            .build();
    }

    /**
     * Returns null for an exception {@link DbExceptionResolver} does not resolve, so that it fails the request.
     */
    private static ModelAndView writeTheResolution(
        HttpServletRequest request, HttpServletResponse response, Object handler, Exception ex) {
        ErrorResolution resolution = new DbExceptionResolver().tryResolve(ex).orElse(null);
        if (resolution == null) {
            return null;
        }
        response.setStatus(resolution.getStatus());
        try {
            response.getWriter().write(resolution.getMessageResource().getMessageKey() + " "
                + Arrays.toString(resolution.getArgs()));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return new ModelAndView();
    }

    private static String queryJson(String queryString, boolean nativeSql) {
        return "{\"queryString\": \"" + queryString.replace("\"", "\\\"") + "\", \"nativeSql\": " + nativeSql
            + ", \"type\": \"SELECT\", \"parameters\": []}";
    }

    private static MockHttpServletResponse testRun(String queryJson) throws Exception {
        MockMultipartFile wmDataJson = new MockMultipartFile(MultipartConstants.WM_DATA_JSON, "",
            MediaType.APPLICATION_JSON_VALUE, queryJson.getBytes(StandardCharsets.UTF_8));
        return mockMvc.perform(multipart("/" + SERVICE_ID + "/queries/test_run").file(wmDataJson)
                .param("page", "0").param("size", "10"))
            .andReturn().getResponse();
    }

    @Test
    void aTestRunRequestReturnsTheResultsAndTheirMetadata() throws Exception {
        MockHttpServletResponse response = testRun(queryJson("select count(*) as \"total\" from Employee", true));

        String body = response.getContentAsString();
        assertEquals(200, response.getStatus(), body);
        assertTrue(body.contains("\"results\""), body);
        assertTrue(body.contains("\"returnProperties\""), body);
        assertTrue(body.contains("\"total\""), body);
    }

    @Test
    void aTestRunRequestWithAQueryHibernateRejectsIsABadRequestWithTheMessageOfHibernate() throws Exception {
        MockHttpServletResponse response = testRun(queryJson("from Employee where where where", false));

        String body = response.getContentAsString();
        assertEquals(400, response.getStatus(), body);
        assertTrue(body.contains(MessageResource.INVALID_INPUT.getMessageKey()), body);
        assertTrue(body.contains("from Employee where where where"), body);
    }

    @Test
    void anExecuteRequestReturnsTheResults() throws Exception {
        MockHttpServletResponse response = mockMvc.perform(post("/" + SERVICE_ID + "/queries/execute")
                .contentType(MediaType.APPLICATION_JSON)
                .content(queryJson("select count(*) as \"total\" from Employee", true))
                .param("page", "0").param("size", "10"))
            .andReturn().getResponse();

        String body = response.getContentAsString();
        assertEquals(200, response.getStatus(), body);
        assertTrue(body.contains("\"total\""), body);
    }
}
