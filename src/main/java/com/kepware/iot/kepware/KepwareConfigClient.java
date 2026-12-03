package com.kepware.iot.kepware;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Component
public class KepwareConfigClient {

    private static final String PROJECT_PREFIX = "/config/v1/project";
    private static final ParameterizedTypeReference<Map<String, Object>> MAP_TYPE = new ParameterizedTypeReference<>() {};

    private final RestClient restClient;

    public KepwareConfigClient(@Qualifier("kepwareConfigRestClient") RestClient restClient) {
        this.restClient = restClient;
    }

    @SuppressWarnings("unchecked")
    public List<Map<String, Object>> getList(String... pathSegments) {
        try {
            Object body = restClient.get()
                    .uri(uriBuilder -> uriBuilder.path(PROJECT_PREFIX).pathSegment(pathSegments).build())
                    .retrieve()
                    .body(Object.class);
            if (body instanceof List<?> list) {
                return (List<Map<String, Object>>) list;
            }
            if (body instanceof Map<?, ?> map && map.get("value") instanceof List<?> list) {
                return (List<Map<String, Object>>) list;
            }
            return Collections.emptyList();
        } catch (RestClientResponseException ex) {
            throw translateException("GET", pathSegments, ex);
        } catch (RestClientException ex) {
            throw translateTransportException("GET", pathSegments, ex);
        }
    }

    public Map<String, Object> getOne(String... pathSegments) {
        try {
            Map<String, Object> body = restClient.get()
                    .uri(uriBuilder -> uriBuilder.path(PROJECT_PREFIX).pathSegment(pathSegments).build())
                    .retrieve()
                    .body(MAP_TYPE);
            return body != null ? body : Collections.emptyMap();
        } catch (RestClientResponseException ex) {
            throw translateException("GET", pathSegments, ex);
        } catch (RestClientException ex) {
            throw translateTransportException("GET", pathSegments, ex);
        }
    }

    public boolean exists(String... pathSegments) {
        try {
            getOne(pathSegments);
            return true;
        } catch (KepwareException ex) {
            if (ex.getStatusCode() == HttpStatus.NOT_FOUND) {
                return false;
            }
            throw ex;
        }
    }

    public void post(Map<String, Object> payload, String... pathSegments) {
        try {
            restClient.post()
                    .uri(uriBuilder -> uriBuilder.path(PROJECT_PREFIX).pathSegment(pathSegments).build())
                    .body(payload)
                    .retrieve()
                    .toBodilessEntity();
        } catch (RestClientResponseException ex) {
            throw translateException("POST", pathSegments, ex);
        } catch (RestClientException ex) {
            throw translateTransportException("POST", pathSegments, ex);
        }
    }

    public void getAndPut(Map<String, Object> updates, String... pathSegments) {
        Map<String, Object> current = getOne(pathSegments);
        Object projectId = current.get("PROJECT_ID");
        if (projectId == null) {
            throw new KepwareException("Kepware GET response did not return PROJECT_ID for " + String.join("/", pathSegments));
        }

        Map<String, Object> payload = new LinkedHashMap<>(updates);
        payload.put("PROJECT_ID", projectId);

        try {
            restClient.put()
                    .uri(uriBuilder -> uriBuilder.path(PROJECT_PREFIX).pathSegment(pathSegments).build())
                    .body(payload)
                    .retrieve()
                    .toBodilessEntity();
        } catch (RestClientResponseException ex) {
            throw translateException("PUT", pathSegments, ex);
        } catch (RestClientException ex) {
            throw translateTransportException("PUT", pathSegments, ex);
        }
    }

    public void delete(String... pathSegments) {
        try {
            restClient.delete()
                    .uri(uriBuilder -> uriBuilder.path(PROJECT_PREFIX).pathSegment(pathSegments).build())
                    .retrieve()
                    .toBodilessEntity();
        } catch (RestClientResponseException ex) {
            throw translateException("DELETE", pathSegments, ex);
        } catch (RestClientException ex) {
            throw translateTransportException("DELETE", pathSegments, ex);
        }
    }

    public void deleteIfExists(String... pathSegments) {
        try {
            delete(pathSegments);
        } catch (KepwareException ex) {
            if (ex.getStatusCode() != HttpStatus.NOT_FOUND) {
                throw ex;
            }
        }
    }

    private KepwareException translateException(String method, String[] pathSegments, RestClientResponseException ex) {
        if (ex instanceof HttpClientErrorException.NotFound) {
            return new KepwareException("Kepware resource not found (" + method + " " + String.join("/", pathSegments) + ")", ex.getStatusCode());
        }
        return new KepwareException(
                "Kepware Config API " + method + " /" + String.join("/", pathSegments)
                        + " failed (" + ex.getStatusCode() + "): " + ex.getResponseBodyAsString(),
                ex.getStatusCode()
        );
    }

    private KepwareException translateTransportException(String method, String[] pathSegments, RestClientException ex) {
        return new KepwareException(
                "Kepware Config API " + method + " /" + String.join("/", pathSegments)
                        + " failed: " + ex.getMessage(),
                ex
        );
    }
}
