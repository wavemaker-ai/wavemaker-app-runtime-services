/*******************************************************************************
 * Copyright (C) 2025-2026 WaveMaker, Inc. All Rights Reserved.
 *
 * This software is the confidential and proprietary information of WaveMaker, Inc.
 * You shall not disclose such Confidential Information and shall use it only in accordance with the
 * terms of the source code license agreement you entered into with WaveMaker, Inc.
 ******************************************************************************/
package com.wavemaker.runtime.data.support.entity;

import java.io.Serializable;
import java.sql.Timestamp;
import java.time.LocalDateTime;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * Shaped like an entity Studio generates for a table with TIMESTAMP columns, as a customer's existing MySQL table often
 * has them: Studio maps a TIMESTAMP column to {@link Timestamp}, and lets the developer pick {@link LocalDateTime}
 * instead (JavaTypeMappingsFactory), so there is one of each.
 *
 * <p>The one addition to the generated shape is {@code columnDefinition = "timestamp null"}, so hbm2ddl builds the
 * TIMESTAMP column the real table has. Without it Hibernate's MySQLDialect makes a datetime(6), which MySQL does not
 * convert between time zones, and a test could not see the conversion.
 */
@Entity
@Table(name = "`HRDB_TIMESTAMP_EVENT`")
public class HrdbTimestampEvent implements Serializable {

    private Integer eventId;
    private Timestamp occurredAt;
    private LocalDateTime occurredAtLocal;

    @Id
    @Column(name = "`EVENT_ID`", nullable = false, scale = 0, precision = 10)
    public Integer getEventId() {
        return this.eventId;
    }

    public void setEventId(Integer eventId) {
        this.eventId = eventId;
    }

    @Column(name = "`OCCURRED_AT`", nullable = true, columnDefinition = "timestamp null")
    public Timestamp getOccurredAt() {
        return this.occurredAt;
    }

    public void setOccurredAt(Timestamp occurredAt) {
        this.occurredAt = occurredAt;
    }

    @Column(name = "`OCCURRED_AT_LOCAL`", nullable = true, columnDefinition = "timestamp null")
    public LocalDateTime getOccurredAtLocal() {
        return this.occurredAtLocal;
    }

    public void setOccurredAtLocal(LocalDateTime occurredAtLocal) {
        this.occurredAtLocal = occurredAtLocal;
    }
}
