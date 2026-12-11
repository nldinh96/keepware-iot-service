package com.kepware.iot.controller;

import com.kepware.iot.service.MqttTelemetryConsumer;
import com.kepware.iot.service.dlp.FailoverReconcileJob;
import com.kepware.iot.service.dlp.TelemetryDedupIngestService;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.*;

@RestController
@RequestMapping("/api/v1/dlp")
public class DlpController {

    private final JdbcTemplate jdbcTemplate;
    private final TelemetryDedupIngestService dedupIngestService;
    private final FailoverReconcileJob failoverReconcileJob;
    private final MqttTelemetryConsumer mqttConsumer;

    public DlpController(
            JdbcTemplate jdbcTemplate,
            TelemetryDedupIngestService dedupIngestService,
            FailoverReconcileJob failoverReconcileJob,
            ObjectProvider<MqttTelemetryConsumer> mqttConsumerProvider
    ) {
        this.jdbcTemplate = jdbcTemplate;
        this.dedupIngestService = dedupIngestService;
        this.failoverReconcileJob = failoverReconcileJob;
        this.mqttConsumer = mqttConsumerProvider.getIfAvailable();
    }

    @GetMapping("/stats")
    public DlpStatsResponse stats() {
        long processedTotal = queryLong("SELECT COUNT(*) FROM processed_telemetry");
        long processedFromMqtt = queryLong("SELECT COUNT(*) FROM processed_telemetry WHERE ingest_source = 'MQTT'");
        long processedFromFailover = queryLong("SELECT COUNT(*) FROM processed_telemetry WHERE ingest_source = 'FAILOVER'");
        long duplicateTagTsCount = queryLong("""
                SELECT COUNT(*) FROM (
                    SELECT full_tag_path, source_ts, tag_value
                    FROM processed_telemetry
                    GROUP BY full_tag_path, source_ts, tag_value
                    HAVING COUNT(*) > 1
                ) dup
                """);

        long failoverRawTotal = queryLong("SELECT COUNT(*) FROM kepware_failover_raw");
        long failoverRawUnsynced = queryLong("SELECT COUNT(*) FROM kepware_failover_raw WHERE synced = false");
        long failoverRawSynced = queryLong("SELECT COUNT(*) FROM kepware_failover_raw WHERE synced = true");
        long dlqTotal = queryLong("SELECT COUNT(*) FROM telemetry_dlq");

        boolean mqttConnected = mqttConsumer != null && mqttConsumer.isConnected();

        return new DlpStatsResponse(
                mqttConnected,
                processedTotal,
                processedFromMqtt,
                processedFromFailover,
                duplicateTagTsCount,
                failoverRawTotal,
                failoverRawUnsynced,
                failoverRawSynced,
                dlqTotal,
                dedupIngestService.getRuntimeCounters()
        );
    }

    @PostMapping("/reconcile")
    public FailoverReconcileJob.ReconcileBatchResult triggerReconcile() {
        return failoverReconcileJob.reconcileOnce();
    }

    @GetMapping("/dlq")
    public List<Map<String, Object>> recentDlq(@RequestParam(defaultValue = "20") int limit) {
        int safeLimit = Math.max(1, Math.min(limit, 200));
        return jdbcTemplate.queryForList("""
                SELECT id, source_path, topic, raw_payload, error_message, created_at
                FROM telemetry_dlq
                ORDER BY id DESC
                LIMIT ?
                """, safeLimit);
    }

    @GetMapping("/recent")
    public List<Map<String, Object>> recentProcessed(
            @RequestParam(required = false) String tagPath,
            @RequestParam(defaultValue = "30") int limit
    ) {
        int safeLimit = Math.max(1, Math.min(limit, 500));
        if (tagPath != null && !tagPath.isBlank()) {
            return jdbcTemplate.queryForList("""
                    SELECT id, idempotency_key, ingest_source, full_tag_path, tag_value, quality, source_ts, processed_at
                    FROM processed_telemetry
                    WHERE full_tag_path = ?
                    ORDER BY source_ts DESC, id DESC
                    LIMIT ?
                    """, tagPath.trim(), safeLimit);
        }
        return jdbcTemplate.queryForList("""
                SELECT id, idempotency_key, ingest_source, full_tag_path, tag_value, quality, source_ts, processed_at
                FROM processed_telemetry
                ORDER BY source_ts DESC, id DESC
                LIMIT ?
                """, safeLimit);
    }

    /**
     * Checks an integer ramp/counter tag (step = 1) in processed_telemetry for missing gaps and duplicates.
     */
    @GetMapping("/sequence-check")
    public SequenceCheckResponse checkSequence(
            @RequestParam String tagPath,
            @RequestParam(required = false) String sinceIso
    ) {
        List<Map<String, Object>> rows;
        if (sinceIso != null && !sinceIso.isBlank()) {
            Instant since = Instant.parse(sinceIso.trim());
            rows = jdbcTemplate.queryForList("""
                    SELECT tag_value, ingest_source, source_ts
                    FROM processed_telemetry
                    WHERE full_tag_path = ? AND source_ts >= ?
                    ORDER BY source_ts ASC, id ASC
                    """, tagPath.trim(), Timestamp.from(since));
        } else {
            rows = jdbcTemplate.queryForList("""
                    SELECT tag_value, ingest_source, source_ts
                    FROM processed_telemetry
                    WHERE full_tag_path = ?
                    ORDER BY source_ts ASC, id ASC
                    """, tagPath.trim());
        }

        List<Long> numericValues = new ArrayList<>();
        Map<String, Long> bySource = new LinkedHashMap<>();
        for (Map<String, Object> row : rows) {
            String source = String.valueOf(row.get("ingest_source"));
            bySource.merge(source, 1L, Long::sum);
            try {
                numericValues.add(Long.parseLong(String.valueOf(row.get("tag_value")).trim()));
            } catch (NumberFormatException ignored) {
                // Skip non-integer readings if any
            }
        }

        if (numericValues.isEmpty()) {
            return new SequenceCheckResponse(tagPath, rows.size(), 0, null, null, 0, List.of(), 0, bySource);
        }

        TreeMap<Long, Integer> freq = new TreeMap<>();
        for (Long v : numericValues) {
            freq.merge(v, 1, Integer::sum);
        }
        long min = freq.firstKey();
        long max = freq.lastKey();

        List<Long> missingSample = new ArrayList<>();
        long missingCount = 0;
        for (long expected = min; expected <= max; expected++) {
            if (!freq.containsKey(expected)) {
                missingCount++;
                if (missingSample.size() < 20) {
                    missingSample.add(expected);
                }
            }
        }

        long duplicateValueCount = freq.values().stream().filter(c -> c > 1).mapToLong(c -> c - 1L).sum();

        return new SequenceCheckResponse(
                tagPath,
                rows.size(),
                freq.size(),
                min,
                max,
                missingCount,
                missingSample,
                duplicateValueCount,
                bySource
        );
    }

    @DeleteMapping("/demo-reset")
    public Map<String, Object> demoReset() {
        int processedDeleted = jdbcTemplate.update("DELETE FROM processed_telemetry");
        int failoverDeleted = jdbcTemplate.update("DELETE FROM kepware_failover_raw");
        int dlqDeleted = jdbcTemplate.update("DELETE FROM telemetry_dlq");
        dedupIngestService.resetRuntimeCounters();

        Map<String, Object> response = new LinkedHashMap<>();
        response.put("processedDeleted", processedDeleted);
        response.put("failoverRawDeleted", failoverDeleted);
        response.put("dlqDeleted", dlqDeleted);
        response.put("runtimeCountersReset", true);
        return response;
    }

    private long queryLong(String sql) {
        Long value = jdbcTemplate.queryForObject(sql, Long.class);
        return value != null ? value : 0L;
    }

    public record DlpStatsResponse(
            boolean mqttConnected,
            long processedTotal,
            long processedFromMqtt,
            long processedFromFailover,
            long duplicateTagTsValueGroups,
            long failoverRawTotal,
            long failoverRawUnsynced,
            long failoverRawSynced,
            long dlqTotal,
            TelemetryDedupIngestService.RuntimeCounters runtimeCounters
    ) {}

    public record SequenceCheckResponse(
            String tagPath,
            long totalRows,
            long distinctValues,
            Long minValue,
            Long maxValue,
            long missingCount,
            List<Long> missingSample,
            long duplicateValueCount,
            Map<String, Long> countByIngestSource
    ) {}
}
