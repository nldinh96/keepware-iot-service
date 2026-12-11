package com.kepware.iot.service.dlp;

import com.kepware.iot.config.DlpProperties;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.HexFormat;

/**
 * Canonicalizes telemetry fields from both MQTT JSON and Kepware DataLogger ODBC paths
 * so identical VTQ events produce the exact same SHA-256(tag|ts|val) idempotency key.
 */
@Component
public class TelemetryCanonicalizer {

    private final long timestampPrecisionMs;

    public TelemetryCanonicalizer(DlpProperties dlpProperties) {
        this.timestampPrecisionMs = dlpProperties.dedup().timestampPrecisionMs();
    }

    public String computeIdempotencyKey(String fullTagPath, Instant sourceTs, String rawValue) {
        String canonicalTag = canonicalizeTag(fullTagPath);
        long canonicalTs = canonicalizeTimestampMs(sourceTs);
        String canonicalVal = canonicalizeValue(rawValue);
        String material = canonicalTag + "|" + canonicalTs + "|" + canonicalVal;
        return sha256Hex(material);
    }

    public String canonicalizeTag(String fullTagPath) {
        if (fullTagPath == null || fullTagPath.isBlank()) {
            throw new TelemetryParseException("Tag path is blank");
        }
        return fullTagPath.trim();
    }

    public long canonicalizeTimestampMs(Instant sourceTs) {
        if (sourceTs == null) {
            throw new TelemetryParseException("Source timestamp is null");
        }
        long epochMs = sourceTs.toEpochMilli();
        if (timestampPrecisionMs <= 1L) {
            return epochMs;
        }
        return (epochMs / timestampPrecisionMs) * timestampPrecisionMs;
    }

    public String canonicalizeValue(String rawValue) {
        if (rawValue == null) {
            throw new TelemetryParseException("Tag value is null");
        }
        String trimmed = rawValue.trim();
        if (trimmed.equalsIgnoreCase("true")) {
            return "true";
        }
        if (trimmed.equalsIgnoreCase("false")) {
            return "false";
        }
        try {
            BigDecimal bd = new BigDecimal(trimmed);
            if (bd.compareTo(BigDecimal.ZERO) == 0) {
                return "0";
            }
            return bd.stripTrailingZeros().toPlainString();
        } catch (NumberFormatException ignored) {
            return trimmed;
        }
    }

    private String sha256Hex(String input) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(input.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 algorithm unavailable", ex);
        }
    }
}
