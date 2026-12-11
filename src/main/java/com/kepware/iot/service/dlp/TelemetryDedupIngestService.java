package com.kepware.iot.service.dlp;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.sql.Types;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

@Service
public class TelemetryDedupIngestService {

    private static final Logger log = LoggerFactory.getLogger(TelemetryDedupIngestService.class);

    public static final String SOURCE_MQTT = "MQTT";
    public static final String SOURCE_FAILOVER = "FAILOVER";

    private static final String UPSERT_SQL = """
            INSERT INTO processed_telemetry (
                idempotency_key,
                ingest_source,
                full_tag_path,
                tag_value,
                quality,
                source_ts
            ) VALUES (?, ?, ?, ?, ?, ?)
            ON CONFLICT DO NOTHING
            """;

    private static final String INSERT_DLQ_SQL = """
            INSERT INTO telemetry_dlq (source_path, topic, raw_payload, error_message)
            VALUES (?, ?, ?, ?)
            """;

    private final JdbcTemplate jdbcTemplate;
    private final TelemetryCanonicalizer canonicalizer;

    private final AtomicLong mqttInsertedCount = new AtomicLong();
    private final AtomicLong mqttDuplicateSkippedCount = new AtomicLong();
    private final AtomicLong failoverInsertedCount = new AtomicLong();
    private final AtomicLong failoverDuplicateSkippedCount = new AtomicLong();
    private final AtomicLong dlqRecordedCount = new AtomicLong();

    public TelemetryDedupIngestService(JdbcTemplate jdbcTemplate, TelemetryCanonicalizer canonicalizer) {
        this.jdbcTemplate = jdbcTemplate;
        this.canonicalizer = canonicalizer;
    }

    @Transactional
    public IngestResult ingestBatch(List<TelemetryRecord> records, String ingestSource) {
        if (records == null || records.isEmpty()) {
            return new IngestResult(0, 0, 0);
        }

        int inserted = 0;
        int duplicatesSkipped = 0;

        for (TelemetryRecord record : records) {
            String canonicalTag = canonicalizer.canonicalizeTag(record.fullTagPath());
            String canonicalValue = canonicalizer.canonicalizeValue(record.rawValue());
            String idempotencyKey = canonicalizer.computeIdempotencyKey(
                    canonicalTag,
                    record.sourceTs(),
                    canonicalValue
            );

            int affected = jdbcTemplate.update(
                    UPSERT_SQL,
                    ps -> {
                        ps.setString(1, idempotencyKey);
                        ps.setString(2, ingestSource);
                        ps.setString(3, canonicalTag);
                        ps.setString(4, canonicalValue);
                        if (record.quality() != null) {
                            ps.setInt(5, record.quality());
                        } else {
                            ps.setNull(5, Types.INTEGER);
                        }
                        ps.setTimestamp(6, Timestamp.from(record.sourceTs()));
                    }
            );

            if (affected > 0) {
                inserted++;
            } else {
                duplicatesSkipped++;
            }
        }

        if (SOURCE_MQTT.equalsIgnoreCase(ingestSource)) {
            mqttInsertedCount.addAndGet(inserted);
            mqttDuplicateSkippedCount.addAndGet(duplicatesSkipped);
        } else {
            failoverInsertedCount.addAndGet(inserted);
            failoverDuplicateSkippedCount.addAndGet(duplicatesSkipped);
        }

        if (duplicatesSkipped > 0) {
            log.info("Dedup [{}]: total={}, inserted={}, duplicatesSkipped={}",
                    ingestSource, records.size(), inserted, duplicatesSkipped);
        } else {
            log.debug("Ingest [{}]: total={}, inserted={}", ingestSource, records.size(), inserted);
        }

        return new IngestResult(records.size(), inserted, duplicatesSkipped);
    }

    @Transactional
    public void recordDlq(String sourcePath, String topic, String rawPayload, String errorMessage) {
        String safePayload = rawPayload != null ? rawPayload : "";
        String safeError = errorMessage != null ? errorMessage : "Unknown parse error";
        jdbcTemplate.update(INSERT_DLQ_SQL, sourcePath, topic, safePayload, safeError);
        dlqRecordedCount.incrementAndGet();
        log.warn("Recorded telemetry DLQ entry [source={}, topic={}]: {}", sourcePath, topic, safeError);
    }

    public RuntimeCounters getRuntimeCounters() {
        return new RuntimeCounters(
                mqttInsertedCount.get(),
                mqttDuplicateSkippedCount.get(),
                failoverInsertedCount.get(),
                failoverDuplicateSkippedCount.get(),
                dlqRecordedCount.get()
        );
    }

    public void resetRuntimeCounters() {
        mqttInsertedCount.set(0);
        mqttDuplicateSkippedCount.set(0);
        failoverInsertedCount.set(0);
        failoverDuplicateSkippedCount.set(0);
        dlqRecordedCount.set(0);
    }

    public record IngestResult(int total, int inserted, int duplicatesSkipped) {}

    public record RuntimeCounters(
            long mqttInserted,
            long mqttDuplicatesSkipped,
            long failoverInserted,
            long failoverDuplicatesSkipped,
            long dlqRecorded
    ) {}
}
