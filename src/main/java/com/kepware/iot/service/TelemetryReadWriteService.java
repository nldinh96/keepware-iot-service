package com.kepware.iot.service;

import com.influxdb.client.InfluxDBClient;
import com.influxdb.query.FluxRecord;
import com.influxdb.query.FluxTable;
import com.kepware.iot.config.InfluxProperties;
import com.kepware.iot.domain.entity.SignalEntity;
import com.kepware.iot.domain.entity.WriteCommandLogEntity;
import com.kepware.iot.domain.repository.SignalRepository;
import com.kepware.iot.domain.repository.WriteCommandLogRepository;
import com.kepware.iot.dto.TelemetryDtos.*;
import com.kepware.iot.kepware.KepwareGatewayRuntimeClient;
import jakarta.persistence.EntityNotFoundException;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@Service
public class TelemetryReadWriteService {

    private final InfluxDBClient influxDBClient;
    private final InfluxProperties influxProperties;
    private final KepwareGatewayRuntimeClient gatewayRuntimeClient;
    private final SignalRepository signalRepository;
    private final WriteCommandLogRepository writeLogRepository;

    public TelemetryReadWriteService(
            ObjectProvider<InfluxDBClient> influxClientProvider,
            InfluxProperties influxProperties,
            KepwareGatewayRuntimeClient gatewayRuntimeClient,
            SignalRepository signalRepository,
            WriteCommandLogRepository writeLogRepository
    ) {
        this.influxDBClient = influxClientProvider.getIfAvailable();
        this.influxProperties = influxProperties;
        this.gatewayRuntimeClient = gatewayRuntimeClient;
        this.signalRepository = signalRepository;
        this.writeLogRepository = writeLogRepository;
    }

    public List<TelemetryPointDto> queryHistory(String measurement, String tagPath, String start, String stop) {
        if (influxDBClient == null) {
            throw new IllegalStateException("InfluxDB client is disabled or not configured");
        }
        String targetMeasurement = (measurement != null && !measurement.isBlank())
                ? measurement
                : influxProperties.cycleMeasurement();
        String rangeStart = (start != null && !start.isBlank()) ? start : "-1h";
        String rangeStop = (stop != null && !stop.isBlank()) ? stop : "now()";

        StringBuilder flux = new StringBuilder();
        flux.append("from(bucket: \"").append(escapeFlux(influxProperties.bucket())).append("\")")
                .append(" |> range(start: ").append(rangeStart).append(", stop: ").append(rangeStop).append(")")
                .append(" |> filter(fn: (r) => r._measurement == \"").append(escapeFlux(targetMeasurement)).append("\")");

        if (tagPath != null && !tagPath.isBlank()) {
            flux.append(" |> filter(fn: (r) => r.tag_path == \"").append(escapeFlux(tagPath)).append("\")");
        }
        flux.append(" |> sort(columns: [\"_time\"], desc: true) |> limit(n: 200)");

        List<FluxTable> tables = influxDBClient.getQueryApi().query(flux.toString());
        List<TelemetryPointDto> results = new ArrayList<>();
        for (FluxTable table : tables) {
            for (FluxRecord record : table.getRecords()) {
                results.add(new TelemetryPointDto(
                        record.getMeasurement(),
                        record.getTime(),
                        asString(record.getValueByKey("tag_path")),
                        asString(record.getValueByKey("channel")),
                        asString(record.getValueByKey("device")),
                        asString(record.getValueByKey("signal")),
                        record.getValue()
                ));
            }
        }
        return results;
    }

    public LiveReadResponse liveRead(List<Long> signalIds, List<String> tagPaths) {
        List<String> resolvedPaths = new ArrayList<>();
        if (signalIds != null) {
            for (Long id : signalIds) {
                SignalEntity signal = signalRepository.findById(id)
                        .orElseThrow(() -> new EntityNotFoundException("Signal not found: " + id));
                resolvedPaths.add(signal.getFullTagPath());
            }
        }
        if (tagPaths != null) {
            resolvedPaths.addAll(tagPaths);
        }
        if (resolvedPaths.isEmpty()) {
            throw new IllegalArgumentException("At least one signalId or tagPath is required");
        }
        Map<String, Object> response = gatewayRuntimeClient.read(resolvedPaths);
        return new LiveReadResponse(resolvedPaths, response);
    }

    public Map<String, Object> browseGatewayTags() {
        return gatewayRuntimeClient.browse();
    }

    @Transactional
    @SuppressWarnings("unchecked")
    public WriteTagResponse writeTag(WriteTagRequest req) {
        String targetPath = req.fullTagPath();
        Long signalId = req.signalId();
        if (signalId != null) {
            SignalEntity signal = signalRepository.findById(signalId)
                    .orElseThrow(() -> new EntityNotFoundException("Signal not found: " + signalId));
            targetPath = signal.getFullTagPath();
        }
        if (targetPath == null || targetPath.isBlank()) {
            throw new IllegalArgumentException("Either signalId or fullTagPath must be provided");
        }

        Map<String, Object> gatewayResp = gatewayRuntimeClient.write(
                List.of(Map.of("id", targetPath, "v", req.value()))
        );

        boolean success = false;
        String reason = "";
        Object writeResultsObj = gatewayResp.get("writeResults");
        if (writeResultsObj instanceof List<?> results && !results.isEmpty() && results.get(0) instanceof Map<?, ?> first) {
            Object s = first.get("s");
            success = Boolean.TRUE.equals(s);
            Object r = first.get("r");
            reason = r != null ? r.toString() : "";
        }

        WriteCommandLogEntity logEntity = new WriteCommandLogEntity();
        logEntity.setSignalId(signalId);
        logEntity.setFullTagPath(targetPath);
        logEntity.setRequestedValue(String.valueOf(req.value()));
        logEntity.setSuccess(success);
        logEntity.setReason(reason);
        writeLogRepository.save(logEntity);

        return new WriteTagResponse(targetPath, req.value(), success, reason, gatewayResp);
    }

    @Transactional(readOnly = true)
    public List<WriteCommandLogEntity> recentWriteLogs() {
        return writeLogRepository.findTop50ByOrderByExecutedAtDesc();
    }

    private String escapeFlux(String value) {
        return value.replace("\\", "\\\\").replace("\"", "\\\"");
    }

    private String asString(Object val) {
        return val != null ? val.toString() : null;
    }
}
