package com.kepware.iot.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "mqtt")
public record MqttProperties(
        boolean enabled,
        String brokerUrl,
        String clientId,
        String username,
        String password,
        String cycleTopic,
        String onchangeTopic,
        Boolean cleanSession,
        Boolean manualAcks,
        Integer qos,
        Integer keepAliveIntervalSec
) {
    public boolean isCleanSession() {
        return cleanSession != null && cleanSession;
    }

    public boolean isManualAcks() {
        return manualAcks == null || manualAcks;
    }

    public int resolvedQos() {
        return qos != null ? qos : 1;
    }

    public int resolvedKeepAliveIntervalSec() {
        return keepAliveIntervalSec != null ? keepAliveIntervalSec : 15;
    }
}
