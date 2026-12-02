/*******************************************************************************
 * Copyright (C) 2025-2026 WaveMaker, Inc. All Rights Reserved.
 *
 * This software is the confidential and proprietary information of WaveMaker, Inc.
 * You shall not disclose such Confidential Information and shall use it only in accordance with the
 * terms of the source code license agreement you entered into with WaveMaker, Inc.
 ******************************************************************************/
package com.wavemaker.runtime.data.support;

import java.sql.SQLException;
import java.util.Arrays;
import java.util.Locale;

import javax.sql.DataSource;

import org.mariadb.jdbc.MariaDbDataSource;

import com.mysql.cj.jdbc.MysqlDataSource;

/**
 * The JDBC driver MySQL mode connects with, from {@code -Dwm.test.mysql.driver} (mysql when not set). A MySQL app runs
 * on one of two: Studio has given a new app MariaDB Connector/J ({@code org.mariadb.jdbc.Driver}, a
 * {@code jdbc:mariadb://} URL) since WMS-22998 (Oct 2022), while an older app keeps MySQL's Connector/J, which Studio
 * still adds to every app for it (MavenDependencyUtils). Both connect to the same MySQL server.
 */
public enum MySqlDriver {

    /** MySQL Connector/J, the driver of an app made before WMS-22998. */
    MYSQL("com.mysql.cj.jdbc.Driver", "jdbc:mysql://", "useSSL=false&allowPublicKeyRetrieval=true"),

    /** MariaDB Connector/J, the driver Studio gives a new MySQL app. */
    MARIADB("org.mariadb.jdbc.Driver", "jdbc:mariadb://", "allowPublicKeyRetrieval=true");

    private static final MySqlDriver CURRENT = fromSystemProperty();

    private final String driverClass;
    private final String urlPrefix;
    private final String urlParameters;

    MySqlDriver(String driverClass, String urlPrefix, String urlParameters) {
        this.driverClass = driverClass;
        this.urlPrefix = urlPrefix;
        // MySQL 8.4 authenticates with caching_sha2_password, which over a plain connection needs the server's key.
        this.urlParameters = urlParameters;
    }

    public static MySqlDriver current() {
        return CURRENT;
    }

    public String driverClass() {
        return driverClass;
    }

    public String url(String host, int port, String database) {
        return urlPrefix + host + ":" + port + "/" + database + "?" + urlParameters;
    }

    /** A non-pooled DataSource: every getConnection opens a new connection, as the time-zone tests rely on. */
    public DataSource dataSource(String url, String user, String password) {
        if (this == MARIADB) {
            try {
                MariaDbDataSource dataSource = new MariaDbDataSource(url);
                dataSource.setUser(user);
                dataSource.setPassword(password);
                return dataSource;
            } catch (SQLException e) {
                throw new IllegalStateException("Invalid MariaDB URL " + url, e);
            }
        }
        MysqlDataSource dataSource = new MysqlDataSource();
        dataSource.setUrl(url);
        dataSource.setUser(user);
        dataSource.setPassword(password);
        return dataSource;
    }

    private static MySqlDriver fromSystemProperty() {
        String value = System.getProperty("wm.test.mysql.driver", "mysql");
        try {
            return valueOf(value.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Unknown -Dwm.test.mysql.driver=" + value + ", expected one of "
                + Arrays.toString(values()).toLowerCase(Locale.ROOT), e);
        }
    }
}
