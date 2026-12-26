package com.neelastack.wellness;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;

@Entity
public class Batch {
    @Id
    private String id;
    private int capacity;

    protected Batch() {}

    public String getId() { return id; }
    public int getCapacity() { return capacity; }
    void setCapacity(int capacity) { this.capacity = capacity; }
}
