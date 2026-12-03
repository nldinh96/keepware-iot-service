package com.kepware.iot.domain.entity;

import com.kepware.iot.domain.AgentType;
import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "iot_gateway_agents")
public class IoTGatewayAgentEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true)
    private String name;

    @Enumerated(EnumType.STRING)
    @Column(name = "agent_type", nullable = false, length = 30)
    private AgentType agentType;

    @Column(nullable = false)
    private boolean enabled = true;

    @Column(name = "publish_type", length = 30)
    private String publishType;

    @Column(name = "publish_format", length = 20)
    private String publishFormat;

    @Column(name = "rate_ms")
    private Integer rateMs;

    @Column(name = "broker_url")
    private String brokerUrl;

    private String topic;
    private Integer qos;
    private Integer port;

    @Column(name = "use_https")
    private Boolean useHttps;

    @Column(name = "allow_anonymous")
    private Boolean allowAnonymous;

    @Column(name = "enable_write_endpoint")
    private Boolean enableWriteEndpoint;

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
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public AgentType getAgentType() { return agentType; }
    public void setAgentType(AgentType agentType) { this.agentType = agentType; }
    public boolean isEnabled() { return enabled; }
    public void setEnabled(boolean enabled) { this.enabled = enabled; }
    public String getPublishType() { return publishType; }
    public void setPublishType(String publishType) { this.publishType = publishType; }
    public String getPublishFormat() { return publishFormat; }
    public void setPublishFormat(String publishFormat) { this.publishFormat = publishFormat; }
    public Integer getRateMs() { return rateMs; }
    public void setRateMs(Integer rateMs) { this.rateMs = rateMs; }
    public String getBrokerUrl() { return brokerUrl; }
    public void setBrokerUrl(String brokerUrl) { this.brokerUrl = brokerUrl; }
    public String getTopic() { return topic; }
    public void setTopic(String topic) { this.topic = topic; }
    public Integer getQos() { return qos; }
    public void setQos(Integer qos) { this.qos = qos; }
    public Integer getPort() { return port; }
    public void setPort(Integer port) { this.port = port; }
    public Boolean getUseHttps() { return useHttps; }
    public void setUseHttps(Boolean useHttps) { this.useHttps = useHttps; }
    public Boolean getAllowAnonymous() { return allowAnonymous; }
    public void setAllowAnonymous(Boolean allowAnonymous) { this.allowAnonymous = allowAnonymous; }
    public Boolean getEnableWriteEndpoint() { return enableWriteEndpoint; }
    public void setEnableWriteEndpoint(Boolean enableWriteEndpoint) { this.enableWriteEndpoint = enableWriteEndpoint; }
}
