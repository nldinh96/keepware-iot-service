package com.kepware.iot.service;

import com.kepware.iot.config.KepwareProperties;
import com.kepware.iot.domain.AgentType;
import com.kepware.iot.domain.PublishMode;
import com.kepware.iot.domain.entity.IoTGatewayAgentEntity;
import com.kepware.iot.domain.entity.SignalEntity;
import com.kepware.iot.domain.repository.IoTGatewayAgentRepository;
import com.kepware.iot.domain.repository.SignalRepository;
import com.kepware.iot.dto.IoTGatewayDtos.*;
import com.kepware.iot.kepware.KepwareConfigClient;
import com.kepware.iot.kepware.KepwareNameHelper;
import jakarta.persistence.EntityNotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
public class IoTGatewayService {

    private static final String IOT_GATEWAY = "_iot_gateway";
    private static final String MQTT_CLIENTS = "mqtt_clients";
    private static final String REST_SERVERS = "rest_servers";
    private static final String IOT_ITEMS = "iot_items";

    private final KepwareConfigClient kepwareClient;
    private final IoTGatewayAgentRepository agentRepository;
    private final SignalRepository signalRepository;
    private final KepwareProperties kepwareProperties;

    public IoTGatewayService(
            KepwareConfigClient kepwareClient,
            IoTGatewayAgentRepository agentRepository,
            SignalRepository signalRepository,
            KepwareProperties kepwareProperties
    ) {
        this.kepwareClient = kepwareClient;
        this.agentRepository = agentRepository;
        this.signalRepository = signalRepository;
        this.kepwareProperties = kepwareProperties;
    }

    @Transactional
    public SetupDefaultGatewayResponse setupDefaultAgents() {
        KepwareProperties.MqttDefaults mqtt = kepwareProperties.mqttDefaults();
        KepwareProperties.GatewayRest rest = kepwareProperties.gatewayRest();

        IoTGatewayAgentResponse cycleAgent = configureMqttAgent(new ConfigureMqttAgentRequest(
                mqtt.cycleAgentName(),
                PublishMode.CYCLE,
                mqtt.brokerUrl(),
                mqtt.cycleTopic(),
                mqtt.cycleRateMs(),
                1,
                false,
                true
        ));

        IoTGatewayAgentResponse onchangeAgent = configureMqttAgent(new ConfigureMqttAgentRequest(
                mqtt.onchangeAgentName(),
                PublishMode.ON_CHANGE,
                mqtt.brokerUrl(),
                mqtt.onchangeTopic(),
                1000,
                1,
                false,
                true
        ));

        IoTGatewayAgentResponse restServer = configureRestServer(new ConfigureRestServerRequest(
                rest.defaultAgentName(),
                rest.port(),
                rest.useHttps(),
                rest.allowAnonymous(),
                true,
                "*",
                true
        ));

        return new SetupDefaultGatewayResponse(cycleAgent, onchangeAgent, restServer);
    }

    @Transactional
    public IoTGatewayAgentResponse configureMqttAgent(ConfigureMqttAgentRequest req) {
        KepwareNameHelper.validateKepwareName(req.name(), "MQTT agent name");

        boolean isCycle = req.publishMode() == PublishMode.CYCLE;
        int publishType = isCycle ? 0 : 1; // 0 = Interval, 1 = On Data Change
        boolean wideFormat = Boolean.TRUE.equals(req.wideFormat());
        int publishFormat = wideFormat ? 1 : 0; // 0 = Narrow Format (100k RAM buffer), 1 = Wide Format (no RAM buffer)
        int rateMs = req.rateMs() != null ? req.rateMs() : kepwareProperties.mqttDefaults().cycleRateMs();
        int qos = req.qos() != null ? req.qos() : 1;
        String brokerUrl = (req.brokerUrl() != null && !req.brokerUrl().isBlank())
                ? req.brokerUrl()
                : kepwareProperties.mqttDefaults().brokerUrl();
        boolean enabled = req.enabled() == null || req.enabled();

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("common.ALLTYPES_NAME", req.name());
        payload.put("iot_gateway.AGENTTYPES_ENABLED", enabled);
        payload.put("iot_gateway.MQTT_CLIENT_URL", brokerUrl);
        payload.put("iot_gateway.MQTT_CLIENT_TOPIC", req.topic());
        payload.put("iot_gateway.MQTT_CLIENT_QOS", qos);
        payload.put("iot_gateway.AGENTTYPES_PUBLISH_TYPE", publishType);
        payload.put("iot_gateway.AGENTTYPES_RATE_MS", rateMs);
        payload.put("iot_gateway.AGENTTYPES_PUBLISH_FORMAT", publishFormat);
        payload.put("iot_gateway.AGENTTYPES_MESSAGE_FORMAT", 0); // Standard Template JSON

        if (kepwareClient.exists(IOT_GATEWAY, MQTT_CLIENTS, req.name())) {
            payload.remove("common.ALLTYPES_NAME");
            kepwareClient.getAndPut(payload, IOT_GATEWAY, MQTT_CLIENTS, req.name());
        } else {
            kepwareClient.post(payload, IOT_GATEWAY, MQTT_CLIENTS);
        }

        IoTGatewayAgentEntity entity = agentRepository.findByName(req.name()).orElseGet(IoTGatewayAgentEntity::new);
        entity.setName(req.name());
        entity.setAgentType(AgentType.MQTT_CLIENT);
        entity.setEnabled(enabled);
        entity.setPublishType(isCycle ? "INTERVAL" : "ON_DATA_CHANGE");
        entity.setPublishFormat(wideFormat ? "WIDE" : "NARROW");
        entity.setRateMs(rateMs);
        entity.setBrokerUrl(brokerUrl);
        entity.setTopic(req.topic());
        entity.setQos(qos);

        return IoTGatewayAgentResponse.from(agentRepository.save(entity));
    }

    @Transactional
    public IoTGatewayAgentResponse configureRestServer(ConfigureRestServerRequest req) {
        KepwareNameHelper.validateKepwareName(req.name(), "REST server name");

        int port = req.port() != null ? req.port() : kepwareProperties.gatewayRest().port();
        boolean useHttps = req.useHttps() != null ? req.useHttps() : kepwareProperties.gatewayRest().useHttps();
        boolean allowAnon = req.allowAnonymous() != null ? req.allowAnonymous() : kepwareProperties.gatewayRest().allowAnonymous();
        boolean enableWrite = req.enableWriteEndpoint() == null || req.enableWriteEndpoint();
        boolean enabled = req.enabled() == null || req.enabled();

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("common.ALLTYPES_NAME", req.name());
        payload.put("iot_gateway.AGENTTYPES_ENABLED", enabled);
        payload.put("iot_gateway.REST_SERVER_PORT_NUMBER", port);
        payload.put("iot_gateway.REST_SERVER_USE_HTTPS", useHttps);
        payload.put("iot_gateway.REST_SERVER_ALLOW_ANONYMOUS_LOGIN", allowAnon);
        payload.put("iot_gateway.REST_SERVER_ENABLE_WRITE_ENDPOINT", enableWrite);
        if (req.corsAllowedOrigins() != null) {
            payload.put("iot_gateway.REST_SERVER_CORS_ALLOWED_ORIGINS", req.corsAllowedOrigins());
        }

        if (kepwareClient.exists(IOT_GATEWAY, REST_SERVERS, req.name())) {
            payload.remove("common.ALLTYPES_NAME");
            kepwareClient.getAndPut(payload, IOT_GATEWAY, REST_SERVERS, req.name());
        } else {
            kepwareClient.post(payload, IOT_GATEWAY, REST_SERVERS);
        }

        IoTGatewayAgentEntity entity = agentRepository.findByName(req.name()).orElseGet(IoTGatewayAgentEntity::new);
        entity.setName(req.name());
        entity.setAgentType(AgentType.REST_SERVER);
        entity.setEnabled(enabled);
        entity.setPort(port);
        entity.setUseHttps(useHttps);
        entity.setAllowAnonymous(allowAnon);
        entity.setEnableWriteEndpoint(enableWrite);

        return IoTGatewayAgentResponse.from(agentRepository.save(entity));
    }

    @Transactional(readOnly = true)
    public List<IoTGatewayAgentResponse> listAgents() {
        return agentRepository.findAll().stream()
                .map(IoTGatewayAgentResponse::from)
                .toList();
    }

    public List<Map<String, Object>> listKepwareMqttClients() {
        return kepwareClient.getList(IOT_GATEWAY, MQTT_CLIENTS);
    }

    public List<Map<String, Object>> listKepwareRestServers() {
        return kepwareClient.getList(IOT_GATEWAY, REST_SERVERS);
    }

    public RegisterGatewayTagResponse registerTag(RegisterGatewayTagRequest req) {
        KepwareNameHelper.validateKepwareName(req.agentName(), "Agent name");
        AgentType resolvedType = resolveAgentType(req.agentName(), req.agentType());
        String collection = toCollection(resolvedType);

        SignalEntity signal = null;
        if (req.signalId() != null) {
            signal = signalRepository.findById(req.signalId())
                    .orElseThrow(() -> new EntityNotFoundException("Signal not found: " + req.signalId()));
        }

        String fullTagPath = (req.fullTagPath() != null && !req.fullTagPath().isBlank())
                ? req.fullTagPath().trim()
                : (signal != null ? signal.getFullTagPath() : null);
        if (fullTagPath == null || fullTagPath.isBlank()) {
            throw new IllegalArgumentException("Either signalId or fullTagPath must be provided");
        }

        String itemName = (req.itemName() != null && !req.itemName().isBlank())
                ? req.itemName().trim()
                : (signal != null && req.fullTagPath() == null
                        ? signal.getIotItemName()
                        : KepwareNameHelper.toIoTItemName(fullTagPath));
        KepwareNameHelper.validateKepwareName(itemName, "IoT item name");

        int scanRateMs = Math.max(10, req.scanRateMs() != null
                ? req.scanRateMs()
                : (signal != null ? signal.getScanRateMs() : 1000));
        double deadband = req.deadbandPercent() != null
                ? req.deadbandPercent()
                : (signal != null ? signal.getDeadbandPercent() : 0.0);
        boolean sendEveryScan = req.sendEveryScan() != null
                ? req.sendEveryScan()
                : resolveDefaultSendEveryScan(req.agentName(), resolvedType, signal);
        boolean enabled = req.enabled() == null || req.enabled();

        upsertIoTItem(collection, req.agentName(), itemName, fullTagPath, scanRateMs, deadband, sendEveryScan, enabled);
        return new RegisterGatewayTagResponse(
                req.agentName(), resolvedType, itemName, fullTagPath, scanRateMs, deadband, sendEveryScan, enabled
        );
    }

    public List<Map<String, Object>> listAgentItems(String agentName, AgentType agentType) {
        KepwareNameHelper.validateKepwareName(agentName, "Agent name");
        AgentType resolvedType = resolveAgentType(agentName, agentType);
        return kepwareClient.getList(IOT_GATEWAY, toCollection(resolvedType), agentName, IOT_ITEMS);
    }

    public void unregisterTag(String agentName, AgentType agentType, Long signalId, String fullTagPath, String itemName) {
        KepwareNameHelper.validateKepwareName(agentName, "Agent name");
        AgentType resolvedType = resolveAgentType(agentName, agentType);

        String targetItemName = itemName;
        if ((targetItemName == null || targetItemName.isBlank()) && fullTagPath != null && !fullTagPath.isBlank()) {
            targetItemName = KepwareNameHelper.toIoTItemName(fullTagPath.trim());
        }
        if ((targetItemName == null || targetItemName.isBlank()) && signalId != null) {
            SignalEntity signal = signalRepository.findById(signalId)
                    .orElseThrow(() -> new EntityNotFoundException("Signal not found: " + signalId));
            targetItemName = signal.getIotItemName();
        }
        if (targetItemName == null || targetItemName.isBlank()) {
            throw new IllegalArgumentException("One of itemName, fullTagPath, or signalId must be provided");
        }
        KepwareNameHelper.validateKepwareName(targetItemName, "IoT item name");

        kepwareClient.deleteIfExists(IOT_GATEWAY, toCollection(resolvedType), agentName, IOT_ITEMS, targetItemName);
    }

    public void bindSignalToGateway(SignalEntity signal) {
        ensureDefaultAgentsExistOnKepware();

        String mqttAgentName = resolveMqttAgentName(signal.getPublishMode());
        upsertIoTItem(
                MQTT_CLIENTS,
                mqttAgentName,
                signal.getIotItemName(),
                signal.getFullTagPath(),
                Math.max(10, signal.getScanRateMs()),
                signal.getDeadbandPercent(),
                signal.getPublishMode() == PublishMode.CYCLE,
                true
        );

        String restAgentName = kepwareProperties.gatewayRest().defaultAgentName();
        if (signal.isRestExposed()) {
            upsertIoTItem(
                    REST_SERVERS,
                    restAgentName,
                    signal.getIotItemName(),
                    signal.getFullTagPath(),
                    Math.max(10, signal.getScanRateMs()),
                    signal.getDeadbandPercent(),
                    signal.getPublishMode() == PublishMode.CYCLE,
                    true
            );
        } else {
            kepwareClient.deleteIfExists(IOT_GATEWAY, REST_SERVERS, restAgentName, IOT_ITEMS, signal.getIotItemName());
        }
    }

    public void rebindSignal(SignalEntity signal, PublishMode previousMode) {
        if (previousMode != null && previousMode != signal.getPublishMode()) {
            String oldAgent = resolveMqttAgentName(previousMode);
            kepwareClient.deleteIfExists(IOT_GATEWAY, MQTT_CLIENTS, oldAgent, IOT_ITEMS, signal.getIotItemName());
        }
        bindSignalToGateway(signal);
    }

    public void unbindSignalFromGateway(SignalEntity signal) {
        String itemName = signal.getIotItemName();
        kepwareClient.deleteIfExists(IOT_GATEWAY, MQTT_CLIENTS, kepwareProperties.mqttDefaults().cycleAgentName(), IOT_ITEMS, itemName);
        kepwareClient.deleteIfExists(IOT_GATEWAY, MQTT_CLIENTS, kepwareProperties.mqttDefaults().onchangeAgentName(), IOT_ITEMS, itemName);
        kepwareClient.deleteIfExists(IOT_GATEWAY, REST_SERVERS, kepwareProperties.gatewayRest().defaultAgentName(), IOT_ITEMS, itemName);
    }

    private void ensureDefaultAgentsExistOnKepware() {
        KepwareProperties.MqttDefaults mqtt = kepwareProperties.mqttDefaults();
        KepwareProperties.GatewayRest rest = kepwareProperties.gatewayRest();
        if (!kepwareClient.exists(IOT_GATEWAY, MQTT_CLIENTS, mqtt.cycleAgentName())
                || !kepwareClient.exists(IOT_GATEWAY, MQTT_CLIENTS, mqtt.onchangeAgentName())
                || !kepwareClient.exists(IOT_GATEWAY, REST_SERVERS, rest.defaultAgentName())) {
            setupDefaultAgents();
        }
    }

    private void upsertIoTItem(
            String agentCollection,
            String agentName,
            String itemName,
            String fullTagPath,
            int scanRateMs,
            double deadbandPercent,
            boolean sendEveryScan,
            boolean enabled
    ) {
        Map<String, Object> itemPayload = new LinkedHashMap<>();
        itemPayload.put("common.ALLTYPES_NAME", itemName);
        itemPayload.put("iot_gateway.IOT_ITEM_SERVER_TAG", fullTagPath);
        itemPayload.put("iot_gateway.IOT_ITEM_ENABLED", enabled);
        itemPayload.put("iot_gateway.IOT_ITEM_USE_SCAN_RATE", true);
        itemPayload.put("iot_gateway.IOT_ITEM_SCAN_RATE_MS", Math.max(10, scanRateMs));
        itemPayload.put("iot_gateway.IOT_ITEM_DEADBAND_PERCENT", deadbandPercent);
        itemPayload.put("iot_gateway.IOT_ITEM_SEND_EVERY_SCAN", sendEveryScan);

        if (kepwareClient.exists(IOT_GATEWAY, agentCollection, agentName, IOT_ITEMS, itemName)) {
            itemPayload.remove("common.ALLTYPES_NAME");
            itemPayload.remove("iot_gateway.IOT_ITEM_SERVER_TAG");
            kepwareClient.getAndPut(itemPayload, IOT_GATEWAY, agentCollection, agentName, IOT_ITEMS, itemName);
        } else {
            kepwareClient.post(itemPayload, IOT_GATEWAY, agentCollection, agentName, IOT_ITEMS);
        }
    }

    private AgentType resolveAgentType(String agentName, AgentType requestedType) {
        if (requestedType != null) {
            return requestedType;
        }
        return agentRepository.findByName(agentName)
                .map(IoTGatewayAgentEntity::getAgentType)
                .orElseGet(() -> {
                    if (kepwareClient.exists(IOT_GATEWAY, MQTT_CLIENTS, agentName)) {
                        return AgentType.MQTT_CLIENT;
                    }
                    if (kepwareClient.exists(IOT_GATEWAY, REST_SERVERS, agentName)) {
                        return AgentType.REST_SERVER;
                    }
                    throw new EntityNotFoundException("IoT Gateway agent not found: " + agentName);
                });
    }

    private boolean resolveDefaultSendEveryScan(String agentName, AgentType agentType, SignalEntity signal) {
        if (signal != null) {
            return signal.getPublishMode() == PublishMode.CYCLE;
        }
        if (agentType == AgentType.MQTT_CLIENT) {
            return agentRepository.findByName(agentName)
                    .map(a -> "INTERVAL".equalsIgnoreCase(a.getPublishType()))
                    .orElse(false);
        }
        return false;
    }

    private String toCollection(AgentType agentType) {
        return agentType == AgentType.REST_SERVER ? REST_SERVERS : MQTT_CLIENTS;
    }

    private String resolveMqttAgentName(PublishMode mode) {
        return mode == PublishMode.CYCLE
                ? kepwareProperties.mqttDefaults().cycleAgentName()
                : kepwareProperties.mqttDefaults().onchangeAgentName();
    }
}
