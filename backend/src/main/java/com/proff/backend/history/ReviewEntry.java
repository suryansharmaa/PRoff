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

    @Column(name = "started_at")
    Instant startedAt;

    @Column(name = "error_code", length = 64)
    String errorCode;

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

    public void markStarted(Instant startedAt) {
        this.state = "RUNNING";
        this.startedAt = startedAt;
    }

    public void finish(String state, String result) {
        finish(state, result, null);
    }

    public void finish(String state, String result, String errorCode) {
        this.state = state;
        this.result = result;
        this.errorCode = errorCode;
    }

    public UUID id() {
        return id;
    }

    public String repository() {
        return repository;
    }

    public Integer pullNumber() {
        return pullNumber;
    }

    public String jobKey() {
        return jobKey;
    }

    public String ownerId() {
        return ownerId;
    }

    public Instant startedAt() {
        return startedAt;
    }

    public String errorCode() {
        return errorCode;
    }
}
