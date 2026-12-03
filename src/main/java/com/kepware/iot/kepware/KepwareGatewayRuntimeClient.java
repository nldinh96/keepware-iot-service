package com.kepware.iot.kepware;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import java.util.Collections;
import java.util.List;
import java.util.Map;

@Component
public class KepwareGatewayRuntimeClient {

    private static final ParameterizedTypeReference<Map<String, Object>> MAP_TYPE = new ParameterizedTypeReference<>() {};

    private final RestClient restClient;

    public KepwareGatewayRuntimeClient(@Qualifier("kepwareGatewayRestClient") RestClient restClient) {
        this.restClient = restClient;
    }

    public Map<String, Object> browse() {
        try {
            Map<String, Object> body = restClient.get()
                    .uri("/iotgateway/browse")
                    .retrieve()
                    .body(MAP_TYPE);
            return body != null ? body : Collections.emptyMap();
        } catch (RestClientResponseException ex) {
            throw new KepwareException("IoT Gateway browse failed: " + ex.getResponseBodyAsString(), ex.getStatusCode());
        } catch (RestClientException ex) {
            throw new KepwareException("IoT Gateway browse failed: " + ex.getMessage(), ex);
        }
    }

    public Map<String, Object> read(List<String> tagIds) {
        try {
            Map<String, Object> body = restClient.get()
                    .uri(uriBuilder -> {
                        uriBuilder.path("/iotgateway/read");
                        for (String id : tagIds) {
                            uriBuilder.queryParam("ids", id);
                        }
                        return uriBuilder.build();
                    })
                    .retrieve()
                    .body(MAP_TYPE);
            return body != null ? body : Collections.emptyMap();
        } catch (RestClientResponseException ex) {
            throw new KepwareException("IoT Gateway read failed: " + ex.getResponseBodyAsString(), ex.getStatusCode());
        } catch (RestClientException ex) {
            throw new KepwareException("IoT Gateway read failed: " + ex.getMessage(), ex);
        }
    }

    public Map<String, Object> write(List<Map<String, Object>> writeItems) {
        try {
            Map<String, Object> body = restClient.post()
                    .uri("/iotgateway/write")
                    .body(writeItems)
                    .retrieve()
                    .body(MAP_TYPE);
            return body != null ? body : Collections.emptyMap();
        } catch (RestClientResponseException ex) {
            throw new KepwareException("IoT Gateway write failed: " + ex.getResponseBodyAsString(), ex.getStatusCode());
        } catch (RestClientException ex) {
            throw new KepwareException("IoT Gateway write failed: " + ex.getMessage(), ex);
        }
    }
}
