package com.kepware.iot.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "influx")
public record InfluxProperties(
        boolean enabled,
        String url,
        String token,
        String org,
        String bucket,
        String cycleMeasurement,
        String onchangeMeasurement
) {}
