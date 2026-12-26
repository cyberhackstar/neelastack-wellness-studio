package com.neelastack.wellness;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import java.time.Instant;

@Entity
public class Registration {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private String kind;
    private String offer;
    private String batch;
    private String name;
    private String phone;
    private String email;
    @Column(name = "created_at")
    private Instant createdAt;

    private String status = "new";

    protected Registration() {}

    Registration(String kind, String offer, String batch, String name, String phone, String email) {
        this.kind = kind;
        this.offer = offer;
        this.batch = batch;
        this.name = name;
        this.phone = phone;
        this.email = email;
        this.createdAt = Instant.now();
    }

    public Long getId() { return id; }
    public String getStatus() { return status; }
    void setStatus(String status) { this.status = status; }
    public String getKind() { return kind; }
    public String getOffer() { return offer; }
    public String getBatch() { return batch; }
    public String getName() { return name; }
    public String getPhone() { return phone; }
    public String getEmail() { return email; }
    public Instant getCreatedAt() { return createdAt; }
}
