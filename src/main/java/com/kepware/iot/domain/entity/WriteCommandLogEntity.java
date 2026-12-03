package com.kepware.iot.domain.entity;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "write_command_logs")
public class WriteCommandLogEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "signal_id")
    private Long signalId;

    @Column(name = "full_tag_path", nullable = false, length = 512)
    private String fullTagPath;

    @Column(name = "requested_value", nullable = false)
    private String requestedValue;

    @Column(nullable = false)
    private boolean success;

    @Column(length = 500)
    private String reason;

    @Column(name = "executed_at", nullable = false, updatable = false)
    private Instant executedAt;

    @PrePersist
    void onCreate() {
        executedAt = Instant.now();
    }

    public Long getId() { return id; }
    public Long getSignalId() { return signalId; }
    public void setSignalId(Long signalId) { this.signalId = signalId; }
    public String getFullTagPath() { return fullTagPath; }
    public void setFullTagPath(String fullTagPath) { this.fullTagPath = fullTagPath; }
    public String getRequestedValue() { return requestedValue; }
    public void setRequestedValue(String requestedValue) { this.requestedValue = requestedValue; }
    public boolean isSuccess() { return success; }
    public void setSuccess(boolean success) { this.success = success; }
    public String getReason() { return reason; }
    public void setReason(String reason) { this.reason = reason; }
    public Instant getExecutedAt() { return executedAt; }
}
