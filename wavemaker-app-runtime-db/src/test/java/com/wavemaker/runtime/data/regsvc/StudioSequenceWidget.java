package com.wavemaker.runtime.data.regsvc;

import java.io.Serializable;

import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.SequenceGenerator;

/**
 * An entity as Studio generates it for a table whose primary key has the generator type SEQUENCE: the sequence is named
 * and the allocation size is 1, see generatorAnnotations.ftl.
 */
@Entity
public class StudioSequenceWidget implements Serializable {
    @Id
    @SequenceGenerator(name = "generator", sequenceName = "STUDIO_WIDGET_SEQ", allocationSize = 1)
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "generator")
    private Long id;
    private String name;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }
}
