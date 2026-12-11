package com.kepware.iot.service.dlp;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.kepware.iot.config.InfluxProperties;
import com.kepware.iot.config.MqttProperties;
import com.kepware.iot.service.MqttTelemetryConsumer;
import com.kepware.iot.service.TelemetryPayloadParser;
import org.eclipse.paho.client.mqttv3.MqttClient;
import org.eclipse.paho.client.mqttv3.MqttMessage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.test.util.ReflectionTestUtils;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class MqttTelemetryConsumerManualAckTest {

    private TelemetryDedupIngestService dedupIngestService;
    private MqttClient mockMqttClient;
    private MqttTelemetryConsumer consumer;

    @SuppressWarnings("unchecked")
    @BeforeEach
    void setUp() {
        MqttProperties mqttProps = new MqttProperties(
                true,
                "tcp://127.0.0.1:1883",
                "kepware-spring-consumer",
                "",
                "",
                "iot/telemetry/cycle",
                "iot/telemetry/onchange",
                false,
                true,
                1,
                15
        );
        InfluxProperties influxProps = new InfluxProperties(false, "", "", "", "", "device_telemetry", "device_status_events");
        TelemetryPayloadParser parser = new TelemetryPayloadParser(new ObjectMapper());
        dedupIngestService = mock(TelemetryDedupIngestService.class);
        ObjectProvider<com.influxdb.client.InfluxDBClient> emptyInflux = mock(ObjectProvider.class);
        when(emptyInflux.getIfAvailable()).thenReturn(null);

        consumer = new MqttTelemetryConsumer(mqttProps, influxProps, parser, dedupIngestService, emptyInflux);

        mockMqttClient = mock(MqttClient.class);
        when(mockMqttClient.isConnected()).thenReturn(true);
        ReflectionTestUtils.setField(consumer, "mqttClient", mockMqttClient);
    }

    @Test
    void sendsManualPubackOnlyAfterDbIngestSucceeds() throws Exception {
        String payload = """
                {"timestamp": 1760000100000, "values": [{"id": "SimLine1.Motor02.Temp", "v": 42, "q": true, "t": 1760000100000}]}
                """;
        MqttMessage msg = new MqttMessage(payload.getBytes(StandardCharsets.UTF_8));
        msg.setId(101);
        msg.setQos(1);

        consumer.messageArrived("iot/telemetry/onchange", msg);

        verify(dedupIngestService, times(1)).ingestBatch(argThat(list -> list.size() == 1), eq("MQTT"));
        verify(mockMqttClient, times(1)).messageArrivedComplete(101, 1);
        verify(dedupIngestService, never()).recordDlq(any(), any(), any(), any());
    }

    @Test
    void routesMalformedPayloadToDlqAndAcksMessage() throws Exception {
        MqttMessage msg = new MqttMessage("{not-valid-json".getBytes(StandardCharsets.UTF_8));
        msg.setId(202);
        msg.setQos(1);

        consumer.messageArrived("iot/telemetry/onchange", msg);

        verify(dedupIngestService, times(1)).recordDlq(eq("MQTT"), eq("iot/telemetry/onchange"), eq("{not-valid-json"), anyString());
        verify(dedupIngestService, never()).ingestBatch(anyList(), anyString());
        verify(mockMqttClient, times(1)).messageArrivedComplete(202, 1);
    }

    @Test
    void withholdsManualPubackWhenDatabaseCommitFails() throws Exception {
        String payload = """
                {"timestamp": 1760000100000, "values": [{"id": "SimLine1.Motor02.Temp", "v": 42, "q": true, "t": 1760000100000}]}
                """;
        MqttMessage msg = new MqttMessage(payload.getBytes(StandardCharsets.UTF_8));
        msg.setId(303);
        msg.setQos(1);

        doThrow(new DataAccessResourceFailureException("PG down"))
                .when(dedupIngestService).ingestBatch(anyList(), eq("MQTT"));

        assertThatThrownBy(() -> consumer.messageArrived("iot/telemetry/onchange", msg))
                .isInstanceOf(DataAccessResourceFailureException.class);

        verify(mockMqttClient, never()).messageArrivedComplete(anyInt(), anyInt());
    }
}
