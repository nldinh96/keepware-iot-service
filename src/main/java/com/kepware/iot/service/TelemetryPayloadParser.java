package com.kepware.iot.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.influxdb.client.domain.WritePrecision;
import com.influxdb.client.write.Point;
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
}
