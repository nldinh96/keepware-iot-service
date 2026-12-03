package com.kepware.iot.domain.entity;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "kepware_devices")
public class DeviceEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "channel_id", nullable = false)
    private ChannelEntity channel;

    @Column(nullable = false)
    private String name;

    @Column(name = "asset_code", length = 100)
    private String assetCode;

    @Column(nullable = false, length = 100)
    private String driver;

    @Column(name = "device_model", nullable = false)
    private int deviceModel = 0;

    @Column(name = "device_id_string", nullable = false, length = 100)
    private String deviceIdString = "1";

    @Column(name = "scan_mode_rate_ms", nullable = false)
    private int scanModeRateMs = 1000;

    @Column(name = "data_collection", nullable = false)
    private boolean dataCollection = true;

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
    public ChannelEntity getChannel() { return channel; }
    public void setChannel(ChannelEntity channel) { this.channel = channel; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getAssetCode() { return assetCode; }
    public void setAssetCode(String assetCode) { this.assetCode = assetCode; }
    public String getDriver() { return driver; }
    public void setDriver(String driver) { this.driver = driver; }
    public int getDeviceModel() { return deviceModel; }
    public void setDeviceModel(int deviceModel) { this.deviceModel = deviceModel; }
    public String getDeviceIdString() { return deviceIdString; }
    public void setDeviceIdString(String deviceIdString) { this.deviceIdString = deviceIdString; }
    public int getScanModeRateMs() { return scanModeRateMs; }
    public void setScanModeRateMs(int scanModeRateMs) { this.scanModeRateMs = scanModeRateMs; }
    public boolean isDataCollection() { return dataCollection; }
    public void setDataCollection(boolean dataCollection) { this.dataCollection = dataCollection; }
    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
