package com.kepware.iot.service.dlp;

import java.time.Instant;

public record TelemetryRecord(
        String fullTagPath,
        String rawValue,
        Integer quality,
        Instant sourceTs
) {}
