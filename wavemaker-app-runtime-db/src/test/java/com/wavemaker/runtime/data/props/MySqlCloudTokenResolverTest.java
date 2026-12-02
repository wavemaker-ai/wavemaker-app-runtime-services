/*******************************************************************************
 * Copyright (C) 2025-2026 WaveMaker, Inc. All Rights Reserved.
 *
 * This software is the confidential and proprietary information of WaveMaker, Inc.
 * You shall not disclose such Confidential Information and shall use it only in accordance with the
 * terms of the source code license agreement you entered into with WaveMaker, Inc.
 ******************************************************************************/
package com.wavemaker.runtime.data.props;

import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link MySqlCloudTokenResolver}: the {WM_CLOUD_MYSQL_*} tokens a WaveMaker cloud MySQL app has in its connection
 * properties, replaced by the {@code wm.mysqlCloud*} properties, or their defaults when not set.
 * DataServiceMySqlCloudTokensIntegrationTest connects a data service to MySQL through them.
 */
class MySqlCloudTokenResolverTest {

    private static MySqlCloudTokenResolver resolver(Map<String, Object> properties) {
        StandardEnvironment environment = new StandardEnvironment();
        environment.getPropertySources().addFirst(new MapPropertySource("test", properties));
        MySqlCloudTokenResolver resolver = new MySqlCloudTokenResolver();
        resolver.setEnvironment(environment);
        return resolver;
    }

    private static final MySqlCloudTokenResolver CONFIGURED = resolver(Map.of(
        "wm.mysqlCloudHost", "db.example.com:3307",
        "wm.mysqlCloudUsername", "app_user",
        "wm.mysqlCloudPassword", "s3cret"));

    @Test
    void itResolvesOnlyAValueWithACloudToken() {
        assertTrue(CONFIGURED.canResolve("jdbc:mysql://{WM_CLOUD_MYSQL_HOST}/hrdb"));
        assertTrue(CONFIGURED.canResolve("{WM_CLOUD_MYSQL_USER_NAME}"));
        assertTrue(CONFIGURED.canResolve("{WM_CLOUD_MYSQL_PASSWORD}"));
        assertFalse(CONFIGURED.canResolve("jdbc:mysql://localhost:3306/hrdb"));
        assertFalse(CONFIGURED.canResolve("{WM_CLOUD_MYSQL_PORT}"));
    }

    @Test
    void theHostTokenBecomesTheConfiguredHostAndPortReplacingAnyPortAfterIt() {
        assertEquals("jdbc:mysql://db.example.com:3307/hrdb?useUnicode=yes",
            CONFIGURED.resolve("jdbc:mysql://{WM_CLOUD_MYSQL_HOST}/hrdb?useUnicode=yes"));
        assertEquals("jdbc:mysql://db.example.com:3307/hrdb",
            CONFIGURED.resolve("jdbc:mysql://{WM_CLOUD_MYSQL_HOST}:3306/hrdb"));
        assertEquals("jdbc:mariadb://db.example.com:3307/hrdb",
            CONFIGURED.resolve("jdbc:mariadb://{WM_CLOUD_MYSQL_HOST}:3306/hrdb"));
    }

    @Test
    void theUserNameAndPasswordTokensBecomeTheConfiguredValues() {
        assertEquals("app_user", CONFIGURED.resolve("{WM_CLOUD_MYSQL_USER_NAME}"));
        assertEquals("s3cret", CONFIGURED.resolve("{WM_CLOUD_MYSQL_PASSWORD}"));
    }

    @Test
    void everyTokenInOneValueIsResolved() {
        assertEquals("jdbc:mysql://db.example.com:3307/hrdb?user=app_user&password=s3cret",
            CONFIGURED.resolve("jdbc:mysql://{WM_CLOUD_MYSQL_HOST}/hrdb?user={WM_CLOUD_MYSQL_USER_NAME}"
                + "&password={WM_CLOUD_MYSQL_PASSWORD}"));
    }

    @Test
    void withoutTheCloudPropertiesTheDefaultsAreUsed() {
        MySqlCloudTokenResolver defaults = resolver(Map.of());

        assertEquals("jdbc:mysql://localhost:3306/hrdb", defaults.resolve("jdbc:mysql://{WM_CLOUD_MYSQL_HOST}/hrdb"));
        assertEquals("root", defaults.resolve("{WM_CLOUD_MYSQL_USER_NAME}"));
        assertEquals("cloudjee123", defaults.resolve("{WM_CLOUD_MYSQL_PASSWORD}"));
    }

    @Test
    void aValueWithoutATokenIsLeftAsItIs() {
        assertEquals("jdbc:mysql://localhost:3306/hrdb", CONFIGURED.resolve("jdbc:mysql://localhost:3306/hrdb"));
    }
}
