package com.proff.backend.history;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(
    indexes = @Index(columnList = "ownerId,createdAt"),
    uniqueConstraints = @UniqueConstraint(columnNames = "jobKey")
)
public class ReviewEntry {

    @Id
    UUID id;

    @Column(name = "ownerId", nullable = false)
    String ownerId;

    @Column(name = "createdAt", nullable = false)
    Instant createdAt;

    String language;
    String repository;
    Integer pullNumber;

    @Column(name = "jobKey")
    String jobKey;

    String state;

    @Column(columnDefinition = "text")
    String result;

    protected ReviewEntry() {}

    public ReviewEntry(String owner, String language, String repository, Integer pull, String key) {
        this.id = UUID.randomUUID();
        this.ownerId = owner;
        this.createdAt = Instant.now();
        this.language = language;
        this.repository = repository;
        this.pullNumber = pull;
        this.jobKey = key;
        this.state = "QUEUED";
    }

    public void finish(String state, String result) {
        this.state = state;
        this.result = result;
    }

    public UUID id() {
        return id;
    }

    public String repository() {
        return repository;
    }

    public int pullNumber() {
        return pullNumber;
    }

    public String jobKey() {
        return jobKey;
    }

    public String ownerId() {
        return ownerId;
    }
}
