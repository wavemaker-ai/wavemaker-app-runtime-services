package com.wavemaker.runtime.data.regsvc;

import java.io.Serializable;

import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;

/**
 * An entity written by hand with {@code @GeneratedValue(strategy = SEQUENCE)} and no generator name: its ids come from a
 * sequence which Hibernate names, so the name depends on the naming strategy.
 */
@Entity
public class SequenceWidget implements Serializable {
    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE)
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
