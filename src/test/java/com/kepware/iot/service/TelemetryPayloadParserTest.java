package com.kepware.iot.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.influxdb.client.write.Point;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class TelemetryPayloadParserTest {

    private final TelemetryPayloadParser parser = new TelemetryPayloadParser(new ObjectMapper());

    @Test
    void parsesCycleWidePayloadAndFiltersBadQuality() throws IOException {
        String payload = """
                {
                  "timestamp": 1718649610000,
                  "values": [
                    { "id": "SimCh.Motor1.Telemetry.Temperature", "v": 72.5, "q": true, "t": 1718649609900 },
                    { "id": "SimCh.Motor1.Telemetry.Pressure", "v": 101.2, "q": false, "t": 1718649609905 }
                  ]
                }
                """;

        List<Point> points = parser.parseToInfluxPoints(payload, "device_telemetry", "CYCLE");

        assertThat(points).hasSize(1);
        String line = points.get(0).toLineProtocol();
        assertThat(line).startsWith("device_telemetry,");
        assertThat(line).contains("channel=SimCh");
        assertThat(line).contains("device=Motor1");
        assertThat(line).contains("signal=Temperature");
        assertThat(line).contains("mode=CYCLE");
        assertThat(line).contains("value=72.5");
    }

    @Test
    void parsesOnChangeNarrowStatusPayload() throws IOException {
        String payload = """
                {
                  "timestamp": 1718649620000,
                  "values": [
                    { "id": "SimCh.Motor1.Status.State", "v": "FAULT", "q": true, "t": 1718649619950 },
                    { "id": "SimCh.Motor1.Status.Active", "v": true, "q": 192, "t": 1718649619955 }
                  ]
                }
                """;

        List<Point> points = parser.parseToInfluxPoints(payload, "device_status_events", "ON_CHANGE");

        assertThat(points).hasSize(2);
        assertThat(points.get(0).toLineProtocol())
                .startsWith("device_status_events,")
                .contains("mode=ON_CHANGE")
                .contains("value_str=\"FAULT\"");
        assertThat(points.get(1).toLineProtocol())
                .contains("value_bool=true");
    }
}
