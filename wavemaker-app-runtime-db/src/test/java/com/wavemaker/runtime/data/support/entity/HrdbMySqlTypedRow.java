/*******************************************************************************
 * Copyright (C) 2025-2026 WaveMaker, Inc. All Rights Reserved.
 *
 * This software is the confidential and proprietary information of WaveMaker, Inc.
 * You shall not disclose such Confidential Information and shall use it only in accordance with the
 * terms of the source code license agreement you entered into with WaveMaker, Inc.
 ******************************************************************************/
package com.wavemaker.runtime.data.support.entity;

import java.io.Serializable;
import java.sql.Date;
import java.sql.Time;
import java.time.LocalDateTime;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Temporal;
import jakarta.persistence.TemporalType;

/**
 * Shaped like the entity Studio generates for an existing MySQL table with the column types MySQL has and other
 * databases do not, each mapped the way Studio's MySQL type resolution maps it (MySQLSqlTypeResolver,
 * TinyintSqlTypeResolver, JavaTypeMappingsFactory):
 * <ul>
 *   <li>{@code TINYINT(1)}: a BOOLEAN, so a {@link Boolean}</li>
 *   <li>{@code BIGINT UNSIGNED}: a NUMBER of precision 19, so a {@link Long}</li>
 *   <li>{@code YEAR}: a NUMBER of precision 4, so a {@link Short}</li>
 *   <li>{@code TIME}: a TIME, so a {@link Time} with {@code @Temporal(TIME)}</li>
 *   <li>{@code LONGTEXT}, {@code JSON} and {@code ENUM}: a STRING, so a {@link String}</li>
 *   <li>{@code DATE} and {@code DATETIME}, which a legacy table may hold zero dates in: a {@link Date} with
 *   {@code @Temporal(DATE)} and a {@link LocalDateTime}</li>
 *   <li>{@code VARCHAR} in utf8mb4 (MySQL 8's default) and in utf8mb3 (the "utf8" of older tables): a {@link String}</li>
 * </ul>
 * As generated, no column carries a {@code columnDefinition}: the table already exists. hbm2ddl builds a stand-in
 * table on every database; MySqlColumnTypesIntegrationTest replaces it with the real MySQL one.
 */
@Entity
@Table(name = "`HRDB_MYSQL_TYPED_ROW`")
public class HrdbMySqlTypedRow implements Serializable {

    private Integer rowId;
    private Boolean flag;
    private Long bigCount;
    private Short madeYear;
    private Time opensAt;
    private String notes;
    private String attributes;
    private String sizeLabel;
    private Date openedOn;
    private LocalDateTime updatedAt;
    private String name;
    private String legacyName;

    @Id
    @Column(name = "`ROW_ID`", nullable = false, scale = 0, precision = 10)
    public Integer getRowId() {
        return rowId;
    }

    public void setRowId(Integer rowId) {
        this.rowId = rowId;
    }

    @Column(name = "`FLAG`", nullable = true)
    public Boolean getFlag() {
        return flag;
    }

    public void setFlag(Boolean flag) {
        this.flag = flag;
    }

    @Column(name = "`BIG_COUNT`", nullable = true, scale = 0, precision = 19)
    public Long getBigCount() {
        return bigCount;
    }

    public void setBigCount(Long bigCount) {
        this.bigCount = bigCount;
    }

    @Column(name = "`MADE_YEAR`", nullable = true, scale = 0, precision = 4)
    public Short getMadeYear() {
        return madeYear;
    }

    public void setMadeYear(Short madeYear) {
        this.madeYear = madeYear;
    }

    @Temporal(TemporalType.TIME)
    @Column(name = "`OPENS_AT`", nullable = true)
    public Time getOpensAt() {
        return opensAt;
    }

    public void setOpensAt(Time opensAt) {
        this.opensAt = opensAt;
    }

    @Column(name = "`NOTES`", nullable = true, length = 10000)
    public String getNotes() {
        return notes;
    }

    public void setNotes(String notes) {
        this.notes = notes;
    }

    @Column(name = "`ATTRIBUTES`", nullable = true, length = 1000)
    public String getAttributes() {
        return attributes;
    }

    public void setAttributes(String attributes) {
        this.attributes = attributes;
    }

    @Column(name = "`SIZE_LABEL`", nullable = true, length = 1)
    public String getSizeLabel() {
        return sizeLabel;
    }

    public void setSizeLabel(String sizeLabel) {
        this.sizeLabel = sizeLabel;
    }

    @Temporal(TemporalType.DATE)
    @Column(name = "`OPENED_ON`", nullable = true)
    public Date getOpenedOn() {
        return openedOn;
    }

    public void setOpenedOn(Date openedOn) {
        this.openedOn = openedOn;
    }

    @Column(name = "`UPDATED_AT`", nullable = true)
    public LocalDateTime getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(LocalDateTime updatedAt) {
        this.updatedAt = updatedAt;
    }

    @Column(name = "`NAME`", nullable = true, length = 50)
    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    @Column(name = "`LEGACY_NAME`", nullable = true, length = 50)
    public String getLegacyName() {
        return legacyName;
    }

    public void setLegacyName(String legacyName) {
        this.legacyName = legacyName;
    }
}
