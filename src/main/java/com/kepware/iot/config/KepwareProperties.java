package com.kepware.iot.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "kepware")
public record KepwareProperties(
        ConfigApi configApi,
        GatewayRest gatewayRest,
        MqttDefaults mqttDefaults
) {
    public record ConfigApi(String baseUrl, String username, String password) {}

    public record GatewayRest(
            String baseUrl,
            String username,
            String password,
            String defaultAgentName,
            int port,
            boolean useHttps,
            boolean allowAnonymous
    ) {}

    public record MqttDefaults(
            String brokerUrl,
            String cycleAgentName,
            String cycleTopic,
            int cycleRateMs,
            String onchangeAgentName,
            String onchangeTopic
    ) {}
}
