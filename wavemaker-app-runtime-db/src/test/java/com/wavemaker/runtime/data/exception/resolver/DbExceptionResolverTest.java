/*******************************************************************************
 * Copyright (C) 2025-2026 WaveMaker, Inc. All Rights Reserved.
 *
 * This software is the confidential and proprietary information of WaveMaker, Inc.
 * You shall not disclose such Confidential Information and shall use it only in accordance with the
 * terms of the source code license agreement you entered into with WaveMaker, Inc.
 ******************************************************************************/
package com.wavemaker.runtime.data.exception.resolver;

import java.sql.SQLException;

import jakarta.servlet.http.HttpServletResponse;

import org.hibernate.QueryException;
import org.hibernate.exception.ConstraintViolationException;
import org.hibernate.exception.GenericJDBCException;
import org.hibernate.exception.SQLGrammarException;
import org.junit.jupiter.api.Test;
import org.springframework.dao.InvalidDataAccessResourceUsageException;

import com.wavemaker.commons.MessageResource;
import com.wavemaker.runtime.data.exception.BlobContentNotFoundException;
import com.wavemaker.runtime.data.exception.EntityNotFoundException;
import com.wavemaker.runtime.data.exception.InvalidQueryException;
import com.wavemaker.runtime.data.exception.QueryParameterMismatchException;
import com.wavemaker.runtime.exception.resolver.ErrorResolution;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DbExceptionResolverTest {

    @Test
    void anInvalidQueryExceptionIsABadRequestCarryingItsMessage() {
        InvalidQueryException exception = new InvalidQueryException("At 1:20 and token 'where'",
            new IllegalArgumentException());

        ErrorResolution resolution = new DbExceptionResolver().tryResolve(exception).orElseThrow();

        assertEquals(HttpServletResponse.SC_BAD_REQUEST, resolution.getStatus());
        assertSame(MessageResource.INVALID_INPUT, resolution.getMessageResource());
        assertArrayEquals(new Object[]{"At 1:20 and token 'where'"}, resolution.getArgs());
    }

    @Test
    void aConstraintViolationIsABadRequestWithTheRootCauseMessage() {
        ConstraintViolationException exception = new ConstraintViolationException("insert failed",
            new SQLException("duplicate key value"), "uk_name");

        ErrorResolution resolution = new DbExceptionResolver().tryResolve(exception).orElseThrow();

        assertEquals(HttpServletResponse.SC_BAD_REQUEST, resolution.getStatus());
        assertSame(MessageResource.UNEXPECTED_ERROR, resolution.getMessageResource());
        assertArrayEquals(new Object[]{"SQLException: duplicate key value"}, resolution.getArgs());
    }

    @Test
    void anSqlGrammarExceptionIsAnInternalServerError() {
        SQLGrammarException exception = new SQLGrammarException("select failed", new SQLException("bad column"));

        ErrorResolution resolution = new DbExceptionResolver().tryResolve(exception).orElseThrow();

        assertEquals(HttpServletResponse.SC_INTERNAL_SERVER_ERROR, resolution.getStatus());
        assertSame(MessageResource.UNEXPECTED_ERROR, resolution.getMessageResource());
    }

    @Test
    void aQueryExceptionIsABadRequestEvenWhenSpringWrapsIt() {
        DbExceptionResolver resolver = new DbExceptionResolver();
        QueryException queryException = new QueryException("unexpected token");

        for (Exception exception : new Exception[]{queryException,
            new InvalidDataAccessResourceUsageException("wrapped", queryException)}) {
            ErrorResolution resolution = resolver.tryResolve(exception).orElseThrow();

            assertEquals(HttpServletResponse.SC_BAD_REQUEST, resolution.getStatus());
            assertSame(MessageResource.INVALID_INPUT, resolution.getMessageResource());
        }
    }

    @Test
    void anEntityNotFoundExceptionIsNotFound() {
        ErrorResolution resolution = new DbExceptionResolver().tryResolve(new EntityNotFoundException()).orElseThrow();

        assertEquals(HttpServletResponse.SC_NOT_FOUND, resolution.getStatus());
        assertSame(MessageResource.ENTITY_NOT_FOUND, resolution.getMessageResource());
    }

    @Test
    void aGenericJdbcExceptionIsAnInternalServerErrorWithTheRootCauseMessage() {
        GenericJDBCException exception = new GenericJDBCException("call failed", new SQLException("connection reset"));

        ErrorResolution resolution = new DbExceptionResolver().tryResolve(exception).orElseThrow();

        assertEquals(HttpServletResponse.SC_INTERNAL_SERVER_ERROR, resolution.getStatus());
        assertSame(MessageResource.UNEXPECTED_ERROR, resolution.getMessageResource());
        assertArrayEquals(new Object[]{"SQLException: connection reset"}, resolution.getArgs());
    }

    @Test
    void aQueryParameterMismatchIsABadRequest() {
        ErrorResolution resolution = new DbExceptionResolver()
            .tryResolve(new QueryParameterMismatchException("Parameter empId is missing")).orElseThrow();

        assertEquals(HttpServletResponse.SC_BAD_REQUEST, resolution.getStatus());
        assertSame(MessageResource.UNEXPECTED_ERROR, resolution.getMessageResource());
    }

    @Test
    void aMissingBlobIsNotFound() {
        ErrorResolution resolution = new DbExceptionResolver()
            .tryResolve(new BlobContentNotFoundException("No photo for employee 7")).orElseThrow();

        assertEquals(HttpServletResponse.SC_NOT_FOUND, resolution.getStatus());
        assertSame(MessageResource.ENTITY_NOT_FOUND, resolution.getMessageResource());
    }

    @Test
    void aNotFoundExceptionWithItsOwnMessageKeepsItAndItsArgs() {
        MessageResource noPhoto = MessageResource.create("com.wavemaker.test$NoPhoto");

        ErrorResolution resolution = new DbExceptionResolver()
            .tryResolve(new BlobContentNotFoundException(noPhoto, "Employee", 7)).orElseThrow();

        assertEquals(HttpServletResponse.SC_NOT_FOUND, resolution.getStatus());
        assertSame(noPhoto, resolution.getMessageResource());
        assertArrayEquals(new Object[]{"Employee", 7}, resolution.getArgs());
    }

    @Test
    void otherExceptionsAreLeftToTheNextResolver() {
        assertTrue(new DbExceptionResolver().tryResolve(new IllegalStateException()).isEmpty());
    }
}
