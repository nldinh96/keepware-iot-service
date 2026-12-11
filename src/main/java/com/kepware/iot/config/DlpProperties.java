package com.kepware.iot.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "dlp")
public record DlpProperties(
        Reconcile reconcile,
        Dedup dedup
) {
    public DlpProperties {
        if (reconcile == null) {
            reconcile = new Reconcile(true, 2000L, 500);
        }
        if (dedup == null) {
            dedup = new Dedup(1L);
        }
    }

    public record Reconcile(
            boolean enabled,
            long fixedDelayMs,
            int batchSize
    ) {
        public Reconcile {
            if (fixedDelayMs <= 0) {
                fixedDelayMs = 2000L;
            }
            if (batchSize <= 0) {
                batchSize = 500;
            }
        }
    }

    public record Dedup(
            long timestampPrecisionMs
    ) {
        public Dedup {
            if (timestampPrecisionMs <= 0) {
                timestampPrecisionMs = 1L;
            }
        }
    }
}
