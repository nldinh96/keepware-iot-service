package com.kepware.iot;

import okhttp3.mockwebserver.Dispatcher;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.mockwebserver.RecordedRequest;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import java.io.IOException;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class KepwareFlowIntegrationTest {

    private static MockWebServer mockKepware;
    private static final Set<String> createdResources = ConcurrentHashMap.newKeySet();

    @Autowired
    private MockMvc mockMvc;

    @DynamicPropertySource
    static void configureProperties(DynamicPropertyRegistry registry) throws IOException {
        mockKepware = new MockWebServer();
        mockKepware.setDispatcher(new Dispatcher() {
            @Override
            public MockResponse dispatch(RecordedRequest request) {
                String path = request.getPath();
                String method = request.getMethod();

                if ("POST".equals(method) && path != null && path.equals("/iotgateway/write")) {
                    return new MockResponse()
                            .setHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                            .setBody("{\"writeResults\":[{\"id\":\"SimCh.Dev1.Grp1.Temp\",\"s\":true,\"r\":\"\"}]}");
                }
                if ("GET".equals(method) && path != null && path.startsWith("/iotgateway/read")) {
                    return new MockResponse()
                            .setHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                            .setBody("{\"readResults\":[{\"id\":\"SimCh.Dev1.Grp1.Temp\",\"s\":true,\"r\":\"\",\"v\":42,\"t\":1718649600000}]}");
                }
                if ("POST".equals(method) && path != null) {
                    String body = request.getBody().readUtf8();
                    int idx = body.indexOf("\"common.ALLTYPES_NAME\":\"");
                    if (idx >= 0) {
                        int start = idx + "\"common.ALLTYPES_NAME\":\"".length();
                        int end = body.indexOf('"', start);
                        String name = body.substring(start, end);
                        createdResources.add(path + "/" + name);
                    }
                    return new MockResponse().setResponseCode(201);
                }
                if ("GET".equals(method) && path != null) {
                    if (path.endsWith("/iot_items")) {
                        String prefix = path + "/";
                        StringBuilder json = new StringBuilder("[");
                        boolean first = true;
                        for (String r : createdResources) {
                            if (r.startsWith(prefix)) {
                                if (!first) {
                                    json.append(",");
                                }
                                json.append("{\"common.ALLTYPES_NAME\":\"")
                                        .append(r.substring(prefix.length()))
                                        .append("\"}");
                                first = false;
                            }
                        }
                        json.append("]");
                        return new MockResponse()
                                .setHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                                .setBody(json.toString());
                    }
                    if (createdResources.contains(path)) {
                        return new MockResponse()
                                .setHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                                .setBody("{\"PROJECT_ID\":12345}");
                    }
                    return new MockResponse().setResponseCode(404);
                }
                if ("PUT".equals(method) || "DELETE".equals(method)) {
                    if ("DELETE".equals(method) && path != null) {
                        createdResources.remove(path);
                    }
                    return new MockResponse().setResponseCode(200);
                }
                return new MockResponse().setResponseCode(404);
            }
        });
        mockKepware.start();
        String baseUrl = mockKepware.url("/").toString();
        registry.add("kepware.config-api.base-url", () -> baseUrl);
        registry.add("kepware.gateway-rest.base-url", () -> baseUrl);
    }

    @AfterAll
    static void stopMock() throws IOException {
        if (mockKepware != null) {
            mockKepware.shutdown();
        }
    }

    @Test
    void fullHappyPathCrudAndReadWriteFlow() throws Exception {
        // 1. Create Channel
        mockMvc.perform(post("/api/v1/channels")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"SimCh\",\"driver\":\"Simulator\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.name").value("SimCh"));

        // 2. Create Device
        mockMvc.perform(post("/api/v1/devices")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"channelId\":1,\"name\":\"Dev1\",\"assetCode\":\"ASSET-001\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.name").value("Dev1"));

        // 3. Create Signal Group
        mockMvc.perform(post("/api/v1/signal-groups")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"deviceId\":1,\"name\":\"Grp1\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.name").value("Grp1"));

        // 4. Create CYCLE Signal + ON_CHANGE Signal
        mockMvc.perform(post("/api/v1/signals")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "deviceId": 1,
                                  "groupId": 1,
                                  "name": "Temp",
                                  "tagAddress": "R0001",
                                  "publishMode": "CYCLE",
                                  "scanRateMs": 1000
                                }
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.fullTagPath").value("SimCh.Dev1.Grp1.Temp"))
                .andExpect(jsonPath("$.iotItemName").value("SimCh_Dev1_Grp1_Temp"));

        mockMvc.perform(post("/api/v1/signals")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "deviceId": 1,
                                  "groupId": 1,
                                  "name": "AlarmState",
                                  "tagAddress": "K0001",
                                  "publishMode": "ON_CHANGE"
                                }
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.publishMode").value("ON_CHANGE"));

        // 5. Live Read & Write Tag
        mockMvc.perform(get("/api/v1/telemetry/live").param("signalIds", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.gatewayResponse.readResults[0].v").value(42));

        mockMvc.perform(post("/api/v1/telemetry/write")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"signalId\":1,\"value\":99}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true));

        // 5b. Register existing Signal into a custom MQTT agent, list items, and unregister
        mockMvc.perform(post("/api/v1/iot-gateway/mqtt-clients")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "MqttCustomAgent",
                                  "publishMode": "CYCLE",
                                  "topic": "iot/telemetry/custom",
                                  "rateMs": 1000
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("MqttCustomAgent"));

        mockMvc.perform(post("/api/v1/iot-gateway/items")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "agentName": "MqttCustomAgent",
                                  "signalId": 1,
                                  "scanRateMs": 500
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.itemName").value("SimCh_Dev1_Grp1_Temp"))
                .andExpect(jsonPath("$.fullTagPath").value("SimCh.Dev1.Grp1.Temp"))
                .andExpect(jsonPath("$.agentType").value("MQTT_CLIENT"));

        mockMvc.perform(get("/api/v1/iot-gateway/items").param("agentName", "MqttCustomAgent"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0]['common.ALLTYPES_NAME']").value("SimCh_Dev1_Grp1_Temp"));

        mockMvc.perform(delete("/api/v1/iot-gateway/items")
                        .param("agentName", "MqttCustomAgent")
                        .param("signalId", "1"))
                .andExpect(status().isNoContent());

        // 6. Delete Device (should clean up iot_items first)
        mockMvc.perform(delete("/api/v1/devices/1"))
                .andExpect(status().isNoContent());

        assertThat(createdResources.stream().anyMatch(r -> r.contains("SimCh_Dev1_Grp1_Temp"))).isFalse();
    }
}
