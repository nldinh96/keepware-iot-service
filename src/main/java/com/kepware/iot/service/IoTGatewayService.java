package com.kepware.iot.service;

import com.kepware.iot.config.KepwareProperties;
import com.kepware.iot.domain.AgentType;
import com.kepware.iot.domain.PublishMode;
import com.kepware.iot.domain.entity.IoTGatewayAgentEntity;
import com.kepware.iot.domain.entity.SignalEntity;
import com.kepware.iot.domain.repository.IoTGatewayAgentRepository;
import com.kepware.iot.dto.IoTGatewayDtos.*;
import com.kepware.iot.kepware.KepwareConfigClient;
import com.kepware.iot.kepware.KepwareNameHelper;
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
    private final KepwareProperties kepwareProperties;

    public IoTGatewayService(
            KepwareConfigClient kepwareClient,
            IoTGatewayAgentRepository agentRepository,
            KepwareProperties kepwareProperties
    ) {
        this.kepwareClient = kepwareClient;
        this.agentRepository = agentRepository;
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
                true,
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
        boolean wideFormat = req.wideFormat() != null ? req.wideFormat() : isCycle;
        int publishFormat = wideFormat ? 1 : 0; // 0 = Narrow Format, 1 = Wide Format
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

    public void bindSignalToGateway(SignalEntity signal) {
        ensureDefaultAgentsExistOnKepware();

        String mqttAgentName = resolveMqttAgentName(signal.getPublishMode());
        upsertIoTItem(MQTT_CLIENTS, mqttAgentName, signal);

        String restAgentName = kepwareProperties.gatewayRest().defaultAgentName();
        if (signal.isRestExposed()) {
            upsertIoTItem(REST_SERVERS, restAgentName, signal);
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

    private void upsertIoTItem(String agentCollection, String agentName, SignalEntity signal) {
        String itemName = signal.getIotItemName();
        Map<String, Object> itemPayload = new LinkedHashMap<>();
        itemPayload.put("common.ALLTYPES_NAME", itemName);
        itemPayload.put("iot_gateway.IOT_ITEM_SERVER_TAG", signal.getFullTagPath());
        itemPayload.put("iot_gateway.IOT_ITEM_ENABLED", true);
        itemPayload.put("iot_gateway.IOT_ITEM_USE_SCAN_RATE", true);
        itemPayload.put("iot_gateway.IOT_ITEM_SCAN_RATE_MS", Math.max(10, signal.getScanRateMs()));
        itemPayload.put("iot_gateway.IOT_ITEM_DEADBAND_PERCENT", signal.getDeadbandPercent());
        itemPayload.put("iot_gateway.IOT_ITEM_SEND_EVERY_SCAN", signal.getPublishMode() == PublishMode.CYCLE);

        if (kepwareClient.exists(IOT_GATEWAY, agentCollection, agentName, IOT_ITEMS, itemName)) {
            itemPayload.remove("common.ALLTYPES_NAME");
            itemPayload.remove("iot_gateway.IOT_ITEM_SERVER_TAG");
            kepwareClient.getAndPut(itemPayload, IOT_GATEWAY, agentCollection, agentName, IOT_ITEMS, itemName);
        } else {
            kepwareClient.post(itemPayload, IOT_GATEWAY, agentCollection, agentName, IOT_ITEMS);
        }
    }

    private String resolveMqttAgentName(PublishMode mode) {
        return mode == PublishMode.CYCLE
                ? kepwareProperties.mqttDefaults().cycleAgentName()
                : kepwareProperties.mqttDefaults().onchangeAgentName();
    }
}
