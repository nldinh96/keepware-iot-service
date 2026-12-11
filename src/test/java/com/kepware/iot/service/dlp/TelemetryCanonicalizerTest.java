package com.kepware.iot.service.dlp;

import com.kepware.iot.config.DlpProperties;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TelemetryCanonicalizerTest {

    private final TelemetryCanonicalizer canonicalizer = new TelemetryCanonicalizer(
            new DlpProperties(new DlpProperties.Reconcile(false, 2000, 100), new DlpProperties.Dedup(1L))
    );

    @Test
    void producesIdenticalSha256HashForMqttAndDataLoggerFormats() {
        Instant ts = Instant.ofEpochMilli(1760000123456L);

        // MQTT JSON numeric "72.5" vs DataLogger ODBC "72.500000"
        String mqttHash = canonicalizer.computeIdempotencyKey("SimLine1.Motor02.Sensors.Temp", ts, "72.5");
        String odbcHash = canonicalizer.computeIdempotencyKey("  SimLine1.Motor02.Sensors.Temp  ", ts, "72.500000");

        assertThat(mqttHash).hasSize(64).isEqualTo(odbcHash);

        // Integer "42" vs "42.0"
        assertThat(canonicalizer.computeIdempotencyKey("SimLine1.Motor02.Counter", ts, "42"))
                .isEqualTo(canonicalizer.computeIdempotencyKey("SimLine1.Motor02.Counter", ts, "42.00"));

        // Zero formats "0", "0.0", "-0.00"
        assertThat(canonicalizer.computeIdempotencyKey("SimLine1.Motor02.Zero", ts, "0"))
                .isEqualTo(canonicalizer.computeIdempotencyKey("SimLine1.Motor02.Zero", ts, "0.000"));

        // Boolean case-insensitive
        assertThat(canonicalizer.computeIdempotencyKey("SimLine1.Motor02.Run", ts, "true"))
                .isEqualTo(canonicalizer.computeIdempotencyKey("SimLine1.Motor02.Run", ts, "TRUE"));
    }

    @Test
    void rejectsBlankTagOrNullValue() {
        Instant ts = Instant.now();
        assertThatThrownBy(() -> canonicalizer.computeIdempotencyKey(" ", ts, "1"))
                .isInstanceOf(TelemetryParseException.class);
        assertThatThrownBy(() -> canonicalizer.computeIdempotencyKey("A.B.C", ts, null))
                .isInstanceOf(TelemetryParseException.class);
    }
}
