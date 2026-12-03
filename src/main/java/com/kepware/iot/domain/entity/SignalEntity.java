package com.kepware.iot.domain.entity;

import com.kepware.iot.domain.PublishMode;
import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "kepware_signals")
public class SignalEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "device_id", nullable = false)
    private DeviceEntity device;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "group_id")
    private SignalGroupEntity group;

    @Column(nullable = false)
    private String name;

    @Column(name = "tag_address", nullable = false)
    private String tagAddress;

    @Column(name = "data_type", nullable = false)
    private int dataType = 5;

    @Column(name = "read_write_access", nullable = false)
    private int readWriteAccess = 1;

    @Column(name = "scan_rate_ms", nullable = false)
    private int scanRateMs = 100;

    @Enumerated(EnumType.STRING)
    @Column(name = "publish_mode", nullable = false, length = 20)
    private PublishMode publishMode;

    @Column(name = "deadband_percent", nullable = false)
    private double deadbandPercent = 0.0;

    @Column(name = "rest_exposed", nullable = false)
    private boolean restExposed = true;

    @Column(name = "full_tag_path", nullable = false, unique = true, length = 512)
    private String fullTagPath;

    @Column(name = "iot_item_name", nullable = false, length = 512)
    private String iotItemName;

    private String description;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @PrePersist
    void onCreate() {
        Instant now = Instant.now();
        createdAt = now;
        updatedAt = now;
    }

    @PreUpdate
    void onUpdate() {
        updatedAt = Instant.now();
    }

    public Long getId() { return id; }
    public DeviceEntity getDevice() { return device; }
    public void setDevice(DeviceEntity device) { this.device = device; }
    public SignalGroupEntity getGroup() { return group; }
    public void setGroup(SignalGroupEntity group) { this.group = group; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getTagAddress() { return tagAddress; }
    public void setTagAddress(String tagAddress) { this.tagAddress = tagAddress; }
    public int getDataType() { return dataType; }
    public void setDataType(int dataType) { this.dataType = dataType; }
    public int getReadWriteAccess() { return readWriteAccess; }
    public void setReadWriteAccess(int readWriteAccess) { this.readWriteAccess = readWriteAccess; }
    public int getScanRateMs() { return scanRateMs; }
    public void setScanRateMs(int scanRateMs) { this.scanRateMs = scanRateMs; }
    public PublishMode getPublishMode() { return publishMode; }
    public void setPublishMode(PublishMode publishMode) { this.publishMode = publishMode; }
    public double getDeadbandPercent() { return deadbandPercent; }
    public void setDeadbandPercent(double deadbandPercent) { this.deadbandPercent = deadbandPercent; }
    public boolean isRestExposed() { return restExposed; }
    public void setRestExposed(boolean restExposed) { this.restExposed = restExposed; }
    public String getFullTagPath() { return fullTagPath; }
    public void setFullTagPath(String fullTagPath) { this.fullTagPath = fullTagPath; }
    public String getIotItemName() { return iotItemName; }
    public void setIotItemName(String iotItemName) { this.iotItemName = iotItemName; }
    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
