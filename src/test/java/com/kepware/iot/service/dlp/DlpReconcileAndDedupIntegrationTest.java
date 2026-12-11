package com.kepware.iot.service.dlp;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class DlpReconcileAndDedupIntegrationTest {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private TelemetryDedupIngestService dedupIngestService;

    @Autowired
    private FailoverReconcileJob failoverReconcileJob;

    @Autowired
    private MockMvc mockMvc;

    @BeforeEach
    void initDlpTables() {
        jdbcTemplate.execute("""
                CREATE TABLE IF NOT EXISTS kepware_failover_raw (
                    id BIGSERIAL PRIMARY KEY,
                    tag_name VARCHAR(512) NOT NULL,
                    tag_value VARCHAR(255) NOT NULL,
                    quality INTEGER,
                    source_ts TIMESTAMP WITH TIME ZONE NOT NULL,
                    synced BOOLEAN NOT NULL DEFAULT FALSE,
                    inserted_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW()
                )
                """);
        jdbcTemplate.execute("""
                CREATE TABLE IF NOT EXISTS processed_telemetry (
                    id BIGSERIAL PRIMARY KEY,
                    idempotency_key VARCHAR(128) NOT NULL UNIQUE,
                    ingest_source VARCHAR(30) NOT NULL,
                    full_tag_path VARCHAR(512) NOT NULL,
                    tag_value VARCHAR(255) NOT NULL,
                    quality INTEGER,
                    source_ts TIMESTAMP WITH TIME ZONE NOT NULL,
                    processed_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW()
                )
                """);
        jdbcTemplate.execute("""
                CREATE TABLE IF NOT EXISTS telemetry_dlq (
                    id BIGSERIAL PRIMARY KEY,
                    source_path VARCHAR(30) NOT NULL,
                    topic VARCHAR(255),
                    raw_payload TEXT NOT NULL,
                    error_message TEXT NOT NULL,
                    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW()
                )
                """);
        jdbcTemplate.update("DELETE FROM processed_telemetry");
        jdbcTemplate.update("DELETE FROM kepware_failover_raw");
        jdbcTemplate.update("DELETE FROM telemetry_dlq");
        dedupIngestService.resetRuntimeCounters();
    }

    @Test
    void reconcilesFailoverRowsAndDeduplicatesSubsequentMqttRamBufferFlush() throws Exception {
        Instant t1 = Instant.ofEpochMilli(1760000001000L);
        Instant t2 = Instant.ofEpochMilli(1760000002000L);
        Instant t3 = Instant.ofEpochMilli(1760000003000L);

        // Step 3: Kepware DataLogger inserts 3 rows during Mosquitto outage (with ODBC decimal format ".000")
        jdbcTemplate.update(
                "INSERT INTO kepware_failover_raw (tag_name, tag_value, quality, source_ts) VALUES (?, ?, ?, ?)",
                "SimLine1.Motor02.Ramp", "10.000", 192, Timestamp.from(t1)
        );
        jdbcTemplate.update(
                "INSERT INTO kepware_failover_raw (tag_name, tag_value, quality, source_ts) VALUES (?, ?, ?, ?)",
                "SimLine1.Motor02.Ramp", "11.000", 192, Timestamp.from(t2)
        );
        jdbcTemplate.update(
                "INSERT INTO kepware_failover_raw (tag_name, tag_value, quality, source_ts) VALUES (?, ?, ?, ?)",
                "SimLine1.Motor02.Ramp", "12", 192, Timestamp.from(t3)
        );

        // Step 4 & 5: Reconcile Job pulls unsynced rows -> Dedup Engine -> marks synced=true
        FailoverReconcileJob.ReconcileBatchResult reconcile = failoverReconcileJob.reconcileOnce();
        assertThat(reconcile.claimedRows()).isEqualTo(3);
        assertThat(reconcile.inserted()).isEqualTo(3);
        assertThat(reconcile.duplicatesSkipped()).isEqualTo(0);

        Integer remainingUnsynced = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM kepware_failover_raw WHERE synced = false", Integer.class);
        assertThat(remainingUnsynced).isZero();

        // Step 6: Mosquitto recovers -> IoT Gateway flushes RAM buffer (duplicates t2, t3 + new t4)
        Instant t4 = Instant.ofEpochMilli(1760000004000L);
        TelemetryDedupIngestService.IngestResult mqttFlush = dedupIngestService.ingestBatch(
                List.of(
                        new TelemetryRecord("SimLine1.Motor02.Ramp", "11", 192, t2),
                        new TelemetryRecord("SimLine1.Motor02.Ramp", "12.0", 192, t3),
                        new TelemetryRecord("SimLine1.Motor02.Ramp", "13", 192, t4)
                ),
                TelemetryDedupIngestService.SOURCE_MQTT
        );

        assertThat(mqttFlush.total()).isEqualTo(3);
        assertThat(mqttFlush.inserted()).isEqualTo(1);
        assertThat(mqttFlush.duplicatesSkipped()).isEqualTo(2);

        // Verify 0 missing, 0 duplicate via observability APIs
        mockMvc.perform(get("/api/v1/dlp/stats"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.processedTotal").value(4))
                .andExpect(jsonPath("$.processedFromFailover").value(3))
                .andExpect(jsonPath("$.processedFromMqtt").value(1))
                .andExpect(jsonPath("$.duplicateTagTsValueGroups").value(0))
                .andExpect(jsonPath("$.failoverRawUnsynced").value(0))
                .andExpect(jsonPath("$.failoverRawSynced").value(3))
                .andExpect(jsonPath("$.runtimeCounters.mqttDuplicatesSkipped").value(2));

        mockMvc.perform(get("/api/v1/dlp/sequence-check").param("tagPath", "SimLine1.Motor02.Ramp"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.minValue").value(10))
                .andExpect(jsonPath("$.maxValue").value(13))
                .andExpect(jsonPath("$.missingCount").value(0))
                .andExpect(jsonPath("$.duplicateValueCount").value(0));
    }
}
