package com.kepware.iot.service.dlp;

import com.kepware.iot.config.DlpProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

@Service
public class FailoverReconcileJob {

    private static final Logger log = LoggerFactory.getLogger(FailoverReconcileJob.class);

    private static final String SELECT_UNSYNCED_SQL = """
            SELECT id, tag_name, tag_value, quality, source_ts
            FROM kepware_failover_raw
            WHERE synced = false
            ORDER BY source_ts ASC, id ASC
            LIMIT ?
            FOR UPDATE SKIP LOCKED
            """;

    private static final String MARK_SYNCED_SQL = """
            UPDATE kepware_failover_raw
            SET synced = true
            WHERE id = ?
            """;

    private final JdbcTemplate jdbcTemplate;
    private final TelemetryDedupIngestService dedupIngestService;
    private final DlpProperties dlpProperties;

    public FailoverReconcileJob(
            JdbcTemplate jdbcTemplate,
            TelemetryDedupIngestService dedupIngestService,
            DlpProperties dlpProperties
    ) {
        this.jdbcTemplate = jdbcTemplate;
        this.dedupIngestService = dedupIngestService;
        this.dlpProperties = dlpProperties;
    }

    @Scheduled(fixedDelayString = "${dlp.reconcile.fixed-delay-ms:2000}")
    public void scheduledReconcile() {
        if (!dlpProperties.reconcile().enabled()) {
            return;
        }
        try {
            ReconcileBatchResult result = reconcileOnce();
            if (result.claimedRows() > 0) {
                log.info("Reconcile batch complete: claimed={}, inserted={}, duplicatesSkipped={}, dlq={}",
                        result.claimedRows(), result.inserted(), result.duplicatesSkipped(), result.dlqCount());
            }
        } catch (Exception ex) {
            log.error("Failover reconcile job failed (will retry next cycle): {}", ex.getMessage(), ex);
        }
    }

    @Transactional
    public ReconcileBatchResult reconcileOnce() {
        int batchSize = dlpProperties.reconcile().batchSize();
        List<RawFailoverRow> rows = jdbcTemplate.query(
                SELECT_UNSYNCED_SQL,
                (rs, rowNum) -> {
                    long id = rs.getLong("id");
                    String tagName = rs.getString("tag_name");
                    String tagValue = rs.getString("tag_value");
                    Object qualityObj = rs.getObject("quality");
                    Integer quality = qualityObj != null ? ((Number) qualityObj).intValue() : null;
                    Timestamp ts = rs.getTimestamp("source_ts");
                    Instant sourceTs = ts != null ? ts.toInstant() : null;
                    return new RawFailoverRow(id, tagName, tagValue, quality, sourceTs);
                },
                batchSize
        );

        if (rows.isEmpty()) {
            return new ReconcileBatchResult(0, 0, 0, 0);
        }

        List<TelemetryRecord> validRecords = new ArrayList<>(rows.size());
        List<Object[]> syncedIds = new ArrayList<>(rows.size());
        int dlqCount = 0;

        for (RawFailoverRow row : rows) {
            if (row.tagName() == null || row.tagName().isBlank()
                    || row.tagValue() == null
                    || row.sourceTs() == null) {
                dedupIngestService.recordDlq(
                        TelemetryDedupIngestService.SOURCE_FAILOVER,
                        "kepware_failover_raw",
                        row.toString(),
                        "Missing required tag_name/tag_value/source_ts in kepware_failover_raw id=" + row.id()
                );
                dlqCount++;
            } else if (row.quality() != null && row.quality() != 192) {
                log.debug("Skipping bad-quality failover row id={}, tag={}, quality={}",
                        row.id(), row.tagName(), row.quality());
            } else {
                validRecords.add(new TelemetryRecord(
                        row.tagName(),
                        row.tagValue(),
                        row.quality() != null ? row.quality() : 192,
                        row.sourceTs()
                ));
            }
            syncedIds.add(new Object[]{row.id()});
        }

        TelemetryDedupIngestService.IngestResult ingestResult =
                dedupIngestService.ingestBatch(validRecords, TelemetryDedupIngestService.SOURCE_FAILOVER);

        jdbcTemplate.batchUpdate(MARK_SYNCED_SQL, syncedIds);

        return new ReconcileBatchResult(
                rows.size(),
                ingestResult.inserted(),
                ingestResult.duplicatesSkipped(),
                dlqCount
        );
    }

    private record RawFailoverRow(
            long id,
            String tagName,
            String tagValue,
            Integer quality,
            Instant sourceTs
    ) {}

    public record ReconcileBatchResult(
            int claimedRows,
            int inserted,
            int duplicatesSkipped,
            int dlqCount
    ) {}
}
