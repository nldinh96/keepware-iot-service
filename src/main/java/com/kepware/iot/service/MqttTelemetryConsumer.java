package com.kepware.iot.service;

import com.influxdb.client.InfluxDBClient;
import com.influxdb.client.write.Point;
import com.kepware.iot.config.InfluxProperties;
import com.kepware.iot.config.MqttProperties;
import org.eclipse.paho.client.mqttv3.*;
import org.eclipse.paho.client.mqttv3.persist.MemoryPersistence;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.SmartLifecycle;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.util.List;

@Service
@ConditionalOnProperty(prefix = "mqtt", name = "enabled", havingValue = "true", matchIfMissing = true)
public class MqttTelemetryConsumer implements SmartLifecycle, MqttCallbackExtended {

    private static final Logger log = LoggerFactory.getLogger(MqttTelemetryConsumer.class);

    private final MqttProperties mqttProperties;
    private final InfluxProperties influxProperties;
    private final TelemetryPayloadParser payloadParser;
    private final InfluxDBClient influxDBClient;

    private MqttClient mqttClient;
    private volatile boolean running = false;

    public MqttTelemetryConsumer(
            MqttProperties mqttProperties,
            InfluxProperties influxProperties,
            TelemetryPayloadParser payloadParser,
            ObjectProvider<InfluxDBClient> influxClientProvider
    ) {
        this.mqttProperties = mqttProperties;
        this.influxProperties = influxProperties;
        this.payloadParser = payloadParser;
        this.influxDBClient = influxClientProvider.getIfAvailable();
    }

    @Override
    public void start() {
        if (running) {
            return;
        }
        try {
            mqttClient = new MqttClient(
                    mqttProperties.brokerUrl(),
                    mqttProperties.clientId(),
                    new MemoryPersistence()
            );
            mqttClient.setCallback(this);

            MqttConnectOptions options = new MqttConnectOptions();
            options.setAutomaticReconnect(true);
            options.setCleanSession(true);
            options.setConnectionTimeout(10);
            if (mqttProperties.username() != null && !mqttProperties.username().isBlank()) {
                options.setUserName(mqttProperties.username());
                options.setPassword(mqttProperties.password() != null
                        ? mqttProperties.password().toCharArray()
                        : new char[0]);
            }

            mqttClient.connect(options);
            subscribeTopics();
            running = true;
            log.info("Connected to Mosquitto broker at {} and subscribed to [{}] & [{}]",
                    mqttProperties.brokerUrl(), mqttProperties.cycleTopic(), mqttProperties.onchangeTopic());
        } catch (MqttException ex) {
            log.warn("Could not connect to Mosquitto broker at {} on startup: {}",
                    mqttProperties.brokerUrl(), ex.getMessage());
        }
    }

    @Override
    public void stop() {
        running = false;
        if (mqttClient != null) {
            try {
                if (mqttClient.isConnected()) {
                    mqttClient.disconnect();
                }
                mqttClient.close();
            } catch (MqttException ex) {
                log.debug("Error closing MQTT client: {}", ex.getMessage());
            }
        }
    }

    @Override
    public boolean isRunning() {
        return running;
    }

    @Override
    public void connectComplete(boolean reconnect, String serverURI) {
        if (reconnect) {
            try {
                subscribeTopics();
                log.info("Reconnected to Mosquitto broker {}", serverURI);
            } catch (MqttException ex) {
                log.error("Failed to re-subscribe on reconnect", ex);
            }
        }
    }

    @Override
    public void connectionLost(Throwable cause) {
        log.warn("Mosquitto connection lost: {}", cause != null ? cause.getMessage() : "unknown");
    }

    @Override
    public void messageArrived(String topic, MqttMessage message) {
        String payload = new String(message.getPayload(), StandardCharsets.UTF_8);
        boolean isOnChange = topic.equals(mqttProperties.onchangeTopic());
        String measurement = isOnChange
                ? influxProperties.onchangeMeasurement()
                : influxProperties.cycleMeasurement();
        String modeLabel = isOnChange ? "ON_CHANGE" : "CYCLE";

        try {
            List<Point> points = payloadParser.parseToInfluxPoints(payload, measurement, modeLabel);
            if (!points.isEmpty() && influxDBClient != null) {
                influxDBClient.getWriteApiBlocking().writePoints(points);
                log.debug("Wrote {} point(s) from topic '{}' into InfluxDB measurement '{}'",
                        points.size(), topic, measurement);
            }
        } catch (Exception ex) {
            log.error("Failed to process MQTT payload from topic '{}': {}", topic, ex.getMessage(), ex);
        }
    }

    @Override
    public void deliveryComplete(IMqttDeliveryToken token) {
        // Consumer only
    }

    private void subscribeTopics() throws MqttException {
        mqttClient.subscribe(new String[]{
                mqttProperties.cycleTopic(),
                mqttProperties.onchangeTopic()
        }, new int[]{1, 1});
    }
}
