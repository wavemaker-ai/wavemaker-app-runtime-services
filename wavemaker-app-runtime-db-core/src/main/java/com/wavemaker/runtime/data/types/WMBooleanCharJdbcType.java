/*******************************************************************************
 * Copyright (C) 2026 WaveMaker, Inc.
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
package com.wavemaker.runtime.data.types;

import java.sql.CallableStatement;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;

import org.hibernate.dialect.Dialect;
import org.hibernate.dialect.PostgreSQLDialect;
import org.hibernate.type.descriptor.ValueBinder;
import org.hibernate.type.descriptor.ValueExtractor;
import org.hibernate.type.descriptor.WrapperOptions;
import org.hibernate.type.descriptor.java.JavaType;
import org.hibernate.type.descriptor.jdbc.BasicBinder;
import org.hibernate.type.descriptor.jdbc.BasicExtractor;
import org.hibernate.type.descriptor.jdbc.JdbcLiteralFormatter;
import org.hibernate.type.descriptor.jdbc.JdbcType;

import com.wavemaker.runtime.data.dialect.OracleDialect;

/**
 * Maps a Boolean property to a one-character column, writing the characters the apps of 12.1 and earlier wrote on the
 * same database, so data they stored keeps matching filters.
 * <p>
 * Those apps had {@code @Type(type = "yes_no")} or {@code "true_false"} on the field of an entity that maps its
 * getters, so Hibernate 5 ignored it and wrote a plain boolean, which the dialect and the driver turned into:
 * <ul>
 *     <li>'Y'/'N' with the WaveMaker OracleDialect, which mapped booleans to CHAR with Hibernate 5's default
 *     characters,</li>
 *     <li>nothing on Postgres and Redshift, which reject a boolean in a CHAR(1) column, so any stored value comes from
 *     another system and is taken to follow the column's type: 'Y'/'N' or 'T'/'F',</li>
 *     <li>'1'/'0' on the other databases.</li>
 * </ul>
 * A column whose {@code @Type} Hibernate 5 applied (placed where the entity maps its properties) held the type's letters
 * on every database; its letters-only subclasses always write those.
 * <p>
 * Reads accept all of these, in any case: '1', 'Y' and 'T' are true, '0', 'N' and 'F' false. Any other value fails
 * with an error that names the column and the value, instead of being read as null or false, which a later save would
 * write back.
 */
public abstract class WMBooleanCharJdbcType implements JdbcType {

    private final char trueLetter;

    private final char falseLetter;

    private final boolean lettersOnly;

    protected WMBooleanCharJdbcType(char trueLetter, char falseLetter) {
        this(trueLetter, falseLetter, false);
    }

    /**
     * @param lettersOnly whether the type's letters are written on every database
     */
    protected WMBooleanCharJdbcType(char trueLetter, char falseLetter, boolean lettersOnly) {
        this.trueLetter = trueLetter;
        this.falseLetter = falseLetter;
        this.lettersOnly = lettersOnly;
    }

    @Override
    public int getJdbcTypeCode() {
        return Types.CHAR;
    }

    @Override
    public String getFriendlyName() {
        return "CHAR";
    }

    @Override
    public Class<?> getPreferredJavaTypeClass(WrapperOptions options) {
        return String.class;
    }

    /**
     * The character stored for the value on the database of the dialect.
     */
    public char storedCharacter(boolean value, Dialect dialect) {
        if (lettersOnly) {
            return value ? trueLetter : falseLetter;
        }
        if (dialect instanceof OracleDialect) {
            return value ? 'Y' : 'N';
        }
        if (dialect instanceof PostgreSQLDialect) {
            return value ? trueLetter : falseLetter;
        }
        return value ? '1' : '0';
    }

    /**
     * The value of a stored character; null stays null.
     */
    public static Boolean readValue(String stored) {
        if (stored == null) {
            return null;
        }
        String trimmed = stored.trim();
        if (trimmed.length() == 1) {
            switch (Character.toUpperCase(trimmed.charAt(0))) {
                case '1', 'Y', 'T':
                    return true;
                case '0', 'N', 'F':
                    return false;
                default:
                    break;
            }
        }
        throw new IllegalArgumentException("Cannot read '" + stored + "' as a boolean: expected 1/0, Y/N or T/F");
    }

    @Override
    public <X> ValueBinder<X> getBinder(JavaType<X> javaType) {
        return new BasicBinder<>(javaType, this) {
            @Override
            protected void doBind(PreparedStatement statement, X value, int index, WrapperOptions options) throws SQLException {
                statement.setString(index, stored(value, options));
            }

            @Override
            protected void doBind(CallableStatement statement, X value, String name, WrapperOptions options) throws SQLException {
                statement.setString(name, stored(value, options));
            }

            private String stored(X value, WrapperOptions options) {
                return String.valueOf(storedCharacter(javaType.unwrap(value, Boolean.class, options), options.getDialect()));
            }
        };
    }

    @Override
    public <X> ValueExtractor<X> getExtractor(JavaType<X> javaType) {
        return new BasicExtractor<>(javaType, this) {
            @Override
            protected X doExtract(ResultSet resultSet, int index, WrapperOptions options) throws SQLException {
                String stored = resultSet.getString(index);
                try {
                    return javaType.wrap(readValue(stored), options);
                } catch (IllegalArgumentException e) {
                    throw unreadable("column " + resultSet.getMetaData().getColumnLabel(index), e);
                }
            }

            @Override
            protected X doExtract(CallableStatement statement, int index, WrapperOptions options) throws SQLException {
                try {
                    return javaType.wrap(readValue(statement.getString(index)), options);
                } catch (IllegalArgumentException e) {
                    throw unreadable("parameter " + index, e);
                }
            }

            @Override
            protected X doExtract(CallableStatement statement, String name, WrapperOptions options) throws SQLException {
                try {
                    return javaType.wrap(readValue(statement.getString(name)), options);
                } catch (IllegalArgumentException e) {
                    throw unreadable("parameter " + name, e);
                }
            }
        };
    }

    private static IllegalArgumentException unreadable(String source, IllegalArgumentException cause) {
        return new IllegalArgumentException(source + ": " + cause.getMessage(), cause);
    }

    @Override
    public <T> JdbcLiteralFormatter<T> getJdbcLiteralFormatter(JavaType<T> javaType) {
        return (appender, value, dialect, options) -> appender.appendSql(
            "'" + storedCharacter(javaType.unwrap(value, Boolean.class, options), dialect) + "'");
    }
}
