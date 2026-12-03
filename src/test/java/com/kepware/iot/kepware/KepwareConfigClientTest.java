package com.kepware.iot.kepware;

import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.mockwebserver.RecordedRequest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;

import java.io.IOException;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class KepwareConfigClientTest {

    private MockWebServer server;
    private KepwareConfigClient client;

    @BeforeEach
    void setUp() throws IOException {
        server = new MockWebServer();
        server.start();
        RestClient restClient = RestClient.builder()
                .baseUrl(server.url("/").toString())
                .defaultHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                .build();
        client = new KepwareConfigClient(restClient);
    }

    @AfterEach
    void tearDown() throws IOException {
        server.shutdown();
    }

    @Test
    void getAndPutFetchesProjectIdBeforeUpdating() throws InterruptedException {
        server.enqueue(new MockResponse()
                .setHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                .setBody("{\"PROJECT_ID\": 987654321, \"common.ALLTYPES_NAME\": \"Channel1\"}"));
        server.enqueue(new MockResponse().setResponseCode(200));

        client.getAndPut(Map.of("common.ALLTYPES_DESCRIPTION", "Updated desc"), "channels", "Channel1");

        RecordedRequest getReq = server.takeRequest();
        assertThat(getReq.getMethod()).isEqualTo("GET");
        assertThat(getReq.getPath()).isEqualTo("/config/v1/project/channels/Channel1");

        RecordedRequest putReq = server.takeRequest();
        assertThat(putReq.getMethod()).isEqualTo("PUT");
        assertThat(putReq.getPath()).isEqualTo("/config/v1/project/channels/Channel1");
        String body = putReq.getBody().readUtf8();
        assertThat(body).contains("\"PROJECT_ID\":987654321");
        assertThat(body).contains("\"common.ALLTYPES_DESCRIPTION\":\"Updated desc\"");
    }

    @Test
    void deleteIfExistsIgnores404() {
        server.enqueue(new MockResponse().setResponseCode(404).setBody("{\"code\":404}"));
        client.deleteIfExists("channels", "MissingChannel");
        assertThat(server.getRequestCount()).isEqualTo(1);
    }

    @Test
    void getListSupportsDirectJsonArrayAndValueWrapper() {
        server.enqueue(new MockResponse()
                .setHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                .setBody("[{\"common.ALLTYPES_NAME\":\"MqttCycleAgent\"}]"));
        server.enqueue(new MockResponse()
                .setHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                .setBody("[]"));
        server.enqueue(new MockResponse()
                .setHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                .setBody("{\"value\":[{\"common.ALLTYPES_NAME\":\"Channel1\"}]}"));

        List<Map<String, Object>> directArray = client.getList("_iot_gateway", "mqtt_clients");
        List<Map<String, Object>> emptyArray = client.getList("_iot_gateway", "rest_servers");
        List<Map<String, Object>> wrappedArray = client.getList("channels");

        assertThat(directArray).hasSize(1);
        assertThat(directArray.get(0)).containsEntry("common.ALLTYPES_NAME", "MqttCycleAgent");
        assertThat(emptyArray).isEmpty();
        assertThat(wrappedArray).hasSize(1);
        assertThat(wrappedArray.get(0)).containsEntry("common.ALLTYPES_NAME", "Channel1");
    }
}
