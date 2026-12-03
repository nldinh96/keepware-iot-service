package com.kepware.iot.dto;

import jakarta.validation.constraints.NotNull;

import java.time.Instant;
import java.util.List;
import java.util.Map;

public final class TelemetryDtos {

    private TelemetryDtos() {}

    public record WriteTagRequest(
            Long signalId,
            String fullTagPath,
            @NotNull Object value
    ) {}

    public record WriteTagResponse(
            String fullTagPath,
            Object requestedValue,
            boolean success,
            String reason,
            Map<String, Object> rawGatewayResponse
    ) {}

    public record TelemetryPointDto(
            String measurement,
            Instant time,
            String tagPath,
            String channel,
            String device,
            String signal,
            Object value
    ) {}

    public record LiveReadResponse(
            List<String> tagPaths,
            Map<String, Object> gatewayResponse
    ) {}
}
