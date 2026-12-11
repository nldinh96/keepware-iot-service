package com.kepware.iot.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.influxdb.client.domain.WritePrecision;
import com.influxdb.client.write.Point;
import com.kepware.iot.service.dlp.TelemetryParseException;
import com.kepware.iot.service.dlp.TelemetryRecord;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

@Component
public class TelemetryPayloadParser {

    private final ObjectMapper objectMapper;

    public TelemetryPayloadParser(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    public List<TelemetryRecord> parseToTelemetryRecords(String jsonPayload) {
        if (jsonPayload == null || jsonPayload.isBlank()) {
            throw new TelemetryParseException("Empty telemetry payload");
        }

        final JsonNode root;
        try {
            root = objectMapper.readTree(jsonPayload);
        } catch (IOException ex) {
            throw new TelemetryParseException("Invalid JSON payload: " + ex.getMessage(), ex);
        }

        if (root == null || !root.isObject()) {
            throw new TelemetryParseException("Telemetry payload root must be a JSON object");
        }

        JsonNode valuesNode = root.get("values");
        if (valuesNode == null || !valuesNode.isArray()) {
            throw new TelemetryParseException("Telemetry payload missing 'values' array");
        }

        long fallbackTs = root.path("timestamp").asLong(-1L);
        List<TelemetryRecord> records = new ArrayList<>(valuesNode.size());

        for (int i = 0; i < valuesNode.size(); i++) {
            JsonNode item = valuesNode.get(i);
            if (item == null || !item.isObject()) {
                throw new TelemetryParseException("values[" + i + "] must be a JSON object");
            }

            String tagPath = item.path("id").asText(null);
            if (tagPath == null || tagPath.isBlank()) {
                throw new TelemetryParseException("values[" + i + "] missing 'id'");
            }

            JsonNode qNode = item.path("q");
            if (!isGoodQuality(qNode)) {
                continue;
            }
            int quality = resolveQualityCode(qNode);

            JsonNode valueNode = item.get("v");
            if (valueNode == null || valueNode.isMissingNode() || valueNode.isNull()) {
                throw new TelemetryParseException("values[" + i + "] missing 'v' for tag " + tagPath);
            }
            if (valueNode.isContainerNode()) {
                throw new TelemetryParseException("values[" + i + "] has non-scalar 'v' for tag " + tagPath);
            }

            long tsMillis = item.path("t").asLong(fallbackTs);
            if (tsMillis <= 0L) {
                throw new TelemetryParseException("values[" + i + "] missing valid timestamp 't' for tag " + tagPath);
            }

            records.add(new TelemetryRecord(
                    tagPath.trim(),
                    valueNode.asText(),
                    quality,
                    Instant.ofEpochMilli(tsMillis)
            ));
        }
        return records;
    }

    public List<Point> parseToInfluxPoints(String jsonPayload, String measurement, String modeLabel) throws IOException {
        JsonNode root = objectMapper.readTree(jsonPayload);
        long fallbackTs = root.path("timestamp").asLong(System.currentTimeMillis());
        JsonNode valuesNode = root.path("values");

        List<Point> points = new ArrayList<>();
        if (!valuesNode.isArray()) {
            return points;
        }

        for (JsonNode item : valuesNode) {
            String tagPath = item.path("id").asText(null);
            if (tagPath == null || tagPath.isBlank()) {
                continue;
            }
            if (!isGoodQuality(item.path("q"))) {
                continue;
            }

            JsonNode valueNode = item.path("v");
            if (valueNode.isMissingNode() || valueNode.isNull()) {
                continue;
            }

            long tsMillis = item.path("t").asLong(fallbackTs);
            Point point = Point.measurement(measurement)
                    .time(Instant.ofEpochMilli(tsMillis), WritePrecision.MS)
                    .addTag("tag_path", tagPath)
                    .addTag("mode", modeLabel);

            String[] parts = tagPath.split("\\.");
            if (parts.length >= 1) {
                point.addTag("channel", parts[0]);
            }
            if (parts.length >= 2) {
                point.addTag("device", parts[1]);
            }
            if (parts.length >= 3) {
                point.addTag("signal", parts[parts.length - 1]);
            }

            if (valueNode.isNumber()) {
                point.addField("value", valueNode.asDouble());
            } else if (valueNode.isBoolean()) {
                point.addField("value_bool", valueNode.asBoolean());
            } else {
                point.addField("value_str", valueNode.asText());
            }

            points.add(point);
        }
        return points;
    }

    private boolean isGoodQuality(JsonNode qNode) {
        if (qNode.isMissingNode() || qNode.isNull()) {
            return true;
        }
        if (qNode.isBoolean()) {
            return qNode.asBoolean();
        }
        if (qNode.isInt()) {
            return qNode.asInt() == 192;
        }
        return true;
    }

    private int resolveQualityCode(JsonNode qNode) {
        if (qNode.isMissingNode() || qNode.isNull()) {
            return 192;
        }
        if (qNode.isBoolean()) {
            return qNode.asBoolean() ? 192 : 0;
        }
        if (qNode.isInt()) {
            return qNode.asInt();
        }
        return 192;
    }
}
