package com.kepware.iot.service;

import com.influxdb.client.InfluxDBClient;
import com.influxdb.client.write.Point;
import com.kepware.iot.config.InfluxProperties;
import com.kepware.iot.config.MqttProperties;
import com.kepware.iot.service.dlp.TelemetryDedupIngestService;
import com.kepware.iot.service.dlp.TelemetryParseException;
import com.kepware.iot.service.dlp.TelemetryRecord;
import org.eclipse.paho.client.mqttv3.*;
import org.eclipse.paho.client.mqttv3.persist.MemoryPersistence;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.SmartLifecycle;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CompletableFuture;

@Service
@ConditionalOnProperty(prefix = "mqtt", name = "enabled", havingValue = "true", matchIfMissing = true)
public class MqttTelemetryConsumer implements SmartLifecycle, MqttCallbackExtended {

    private static final Logger log = LoggerFactory.getLogger(MqttTelemetryConsumer.class);

    private final MqttProperties mqttProperties;
    private final InfluxProperties influxProperties;
    private final TelemetryPayloadParser payloadParser;
    private final TelemetryDedupIngestService dedupIngestService;
    private final InfluxDBClient influxDBClient;

    private MqttClient mqttClient;
    private volatile boolean running = false;

    public MqttTelemetryConsumer(
            MqttProperties mqttProperties,
            InfluxProperties influxProperties,
            TelemetryPayloadParser payloadParser,
            TelemetryDedupIngestService dedupIngestService,
            ObjectProvider<InfluxDBClient> influxClientProvider
    ) {
        this.mqttProperties = mqttProperties;
        this.influxProperties = influxProperties;
        this.payloadParser = payloadParser;
        this.dedupIngestService = dedupIngestService;
        this.influxDBClient = influxClientProvider.getIfAvailable();
    }

    @Override
    public synchronized void start() {
        if (running) {
            return;
        }
        running = true;
        connectIfNeeded();
    }

    @Scheduled(fixedDelay = 5000)
    public synchronized void ensureConnected() {
        if (!running) {
            return;
        }
        if (mqttClient == null || !mqttClient.isConnected()) {
            connectIfNeeded();
        }
    }

    private void connectIfNeeded() {
        try {
            if (mqttClient == null) {
                mqttClient = new MqttClient(
                        mqttProperties.brokerUrl(),
                        mqttProperties.clientId(),
                        new MemoryPersistence()
                );
                mqttClient.setCallback(this);
                mqttClient.setManualAcks(mqttProperties.isManualAcks());
            }

            if (mqttClient.isConnected()) {
                return;
            }

            MqttConnectOptions options = new MqttConnectOptions();
            options.setAutomaticReconnect(true);
            options.setCleanSession(mqttProperties.isCleanSession());
            options.setKeepAliveInterval(mqttProperties.resolvedKeepAliveIntervalSec());
            options.setConnectionTimeout(10);
            options.setMaxInflight(100);
            if (mqttProperties.username() != null && !mqttProperties.username().isBlank()) {
                options.setUserName(mqttProperties.username());
                options.setPassword(mqttProperties.password() != null
                        ? mqttProperties.password().toCharArray()
                        : new char[0]);
            }

            mqttClient.connect(options);
            subscribeTopics();
            log.info("Connected to Mosquitto {} (clientId={}, cleanSession={}, manualAcks={}) and subscribed to [{}] & [{}]",
                    mqttProperties.brokerUrl(),
                    mqttProperties.clientId(),
                    mqttProperties.isCleanSession(),
                    mqttProperties.isManualAcks(),
                    mqttProperties.cycleTopic(),
                    mqttProperties.onchangeTopic());
        } catch (MqttException ex) {
            log.warn("Could not connect to Mosquitto broker at {} (will retry): {}",
                    mqttProperties.brokerUrl(), ex.getMessage());
        }
    }

    @Override
    public synchronized void stop() {
        running = false;
        if (mqttClient != null) {
            try {
                if (mqttClient.isConnected()) {
                    mqttClient.disconnect();
                }
                mqttClient.close();
            } catch (MqttException ex) {
                log.debug("Error closing MQTT client: {}", ex.getMessage());
            } finally {
                mqttClient = null;
            }
        }
    }

    @Override
    public boolean isRunning() {
        return running;
    }

    public boolean isConnected() {
        return mqttClient != null && mqttClient.isConnected();
    }

    @Override
    public void connectComplete(boolean reconnect, String serverURI) {
        if (reconnect) {
            log.info("Reconnected to Mosquitto broker {} (clientId={}, cleanSession={})",
                    serverURI, mqttProperties.clientId(), mqttProperties.isCleanSession());
            // Never call blocking mqttClient.subscribe() synchronously on Paho's CommsCallback thread,
            // otherwise inbound queued QoS 1 messages fill CommsCallback's queue and deadlock CommsReceiver before SUBACK arrives.
            if (mqttProperties.isCleanSession()) {
                CompletableFuture.runAsync(() -> {
                    try {
                        subscribeTopics();
                    } catch (MqttException ex) {
                        log.error("Failed to re-subscribe on reconnect", ex);
                    }
                });
            }
        }
    }

    @Override
    public void connectionLost(Throwable cause) {
        log.warn("Mosquitto connection lost: {}", cause != null ? cause.getMessage() : "unknown");
    }

    @Override
    public void messageArrived(String topic, MqttMessage message) throws Exception {
        String payload = new String(message.getPayload(), StandardCharsets.UTF_8);

        List<TelemetryRecord> records;
        try {
            records = payloadParser.parseToTelemetryRecords(payload);
        } catch (TelemetryParseException parseEx) {
            // Malformed payload -> persist into telemetry_dlq, then ACK so it does not block the broker queue
            dedupIngestService.recordDlq(
                    TelemetryDedupIngestService.SOURCE_MQTT,
                    topic,
                    payload,
                    parseEx.getMessage()
            );
            acknowledgeIfManual(message);
            return;
        }

        try {
            // Primary durable storage: PostgreSQL processed_telemetry with SHA-256 idempotency_key dedup
            dedupIngestService.ingestBatch(records, TelemetryDedupIngestService.SOURCE_MQTT);

            // Optional mirror to InfluxDB when influx.enabled=true (best-effort)
            mirrorToInfluxIfEnabled(topic, payload);

            // Manual PUBACK ONLY after durable PostgreSQL commit succeeds
            acknowledgeIfManual(message);
        } catch (Exception dbOrProcessingEx) {
            log.error("Failed to persist MQTT message (msgId={}, qos={}) from topic '{}' — withholding PUBACK for broker redelivery: {}",
                    message.getId(), message.getQos(), topic, dbOrProcessingEx.getMessage());
            // Re-throw so Paho does NOT send PUBACK; automaticReconnect + cleanSession=false triggers broker redelivery
            throw dbOrProcessingEx;
        }
    }

    @Override
    public void deliveryComplete(IMqttDeliveryToken token) {
        // Consumer only
    }

    private void acknowledgeIfManual(MqttMessage message) throws MqttException {
        if (mqttProperties.isManualAcks() && mqttClient != null && mqttClient.isConnected()) {
            mqttClient.messageArrivedComplete(message.getId(), message.getQos());
        }
    }

    private void mirrorToInfluxIfEnabled(String topic, String payload) {
        if (influxDBClient == null) {
            return;
        }
        try {
            boolean isOnChange = topic.equals(mqttProperties.onchangeTopic());
            String measurement = isOnChange
                    ? influxProperties.onchangeMeasurement()
                    : influxProperties.cycleMeasurement();
            String modeLabel = isOnChange ? "ON_CHANGE" : "CYCLE";
            List<Point> points = payloadParser.parseToInfluxPoints(payload, measurement, modeLabel);
            if (!points.isEmpty()) {
                influxDBClient.getWriteApiBlocking().writePoints(points);
            }
        } catch (Exception ex) {
            log.warn("Optional InfluxDB mirror failed (PostgreSQL commit already succeeded): {}", ex.getMessage());
        }
    }

    private void subscribeTopics() throws MqttException {
        int qos = mqttProperties.resolvedQos();
        mqttClient.subscribe(new String[]{
                mqttProperties.cycleTopic(),
                mqttProperties.onchangeTopic()
        }, new int[]{qos, qos});
    }
}
