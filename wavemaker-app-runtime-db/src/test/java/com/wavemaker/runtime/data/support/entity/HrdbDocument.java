/*******************************************************************************
 * Copyright (C) 2025-2026 WaveMaker, Inc. All Rights Reserved.
 *
 * This software is the confidential and proprietary information of WaveMaker, Inc.
 * You shall not disclose such Confidential Information and shall use it only in accordance with the
 * terms of the source code license agreement you entered into with WaveMaker, Inc.
 ******************************************************************************/
package com.wavemaker.runtime.data.support.entity;

import java.io.Serializable;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import org.hibernate.annotations.GenericGenerator;

/**
 * Shaped like an entity Studio generates for a table whose id is marked "unique id" in the data model
 * (wavemaker-studio-app-db-impl, templates/data/pojo/generatorAnnotations.ftl, type UNIQUE_ID): Hibernate's "guid"
 * strategy, named through {@link GenericGenerator}.
 */
@Entity
@Table(name = "`HRDB_DOCUMENT`")
public class HrdbDocument implements Serializable {

    private String documentId;
    private String title;

    @Id
    @GenericGenerator(name = "generator", strategy = "guid", parameters = {})
    @GeneratedValue(generator = "generator")
    @Column(name = "`DOCUMENT_ID`", nullable = false, length = 255)
    public String getDocumentId() {
        return documentId;
    }

    public void setDocumentId(String documentId) {
        this.documentId = documentId;
    }

    @Column(name = "`TITLE`", nullable = false, length = 255)
    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }
}
