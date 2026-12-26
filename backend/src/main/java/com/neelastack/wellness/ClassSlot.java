package com.neelastack.wellness;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;

@Entity
public class ClassSlot {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "weekday")
    private int day;
    @Column(name = "start_time")
    private String time;
    private String name;
    @Column(name = "minutes")
    private int min;
    private String level;

    protected ClassSlot() {}

    ClassSlot(ClassRequest r) {
        apply(r);
    }

    void apply(ClassRequest r) {
        day = r.day();
        time = r.time();
        name = r.name().strip();
        min = r.min();
        level = r.level().strip();
    }

    public Long getId() { return id; }
    public int getDay() { return day; }
    public String getTime() { return time; }
    public String getName() { return name; }
    public int getMin() { return min; }
    public String getLevel() { return level; }
}
