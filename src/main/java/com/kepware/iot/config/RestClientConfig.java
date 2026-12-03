package com.kepware.iot.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.BufferingClientHttpRequestFactory;
import org.springframework.http.client.ClientHttpRequestFactory;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;

@Configuration
public class RestClientConfig {

    @Bean("kepwareConfigRestClient")
    public RestClient kepwareConfigRestClient(KepwareProperties properties) {
        return buildBasicAuthClient(
                properties.configApi().baseUrl(),
                properties.configApi().username(),
                properties.configApi().password()
        );
    }

    @Bean("kepwareGatewayRestClient")
    public RestClient kepwareGatewayRestClient(KepwareProperties properties) {
        return buildBasicAuthClient(
                properties.gatewayRest().baseUrl(),
                properties.gatewayRest().username(),
                properties.gatewayRest().password()
        );
    }

    private RestClient buildBasicAuthClient(String baseUrl, String username, String password) {
        HttpClient httpClient = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(Duration.ofSeconds(5))
                .build();
        JdkClientHttpRequestFactory jdkFactory = new JdkClientHttpRequestFactory(httpClient);
        jdkFactory.setReadTimeout(Duration.ofSeconds(15));
        // Buffer bodies so POST/PUT send Content-Length rather than chunked transfer encoding,
        // which KEPServerEX 6.18's embedded HTTP server rejects by closing the socket.
        ClientHttpRequestFactory requestFactory = new BufferingClientHttpRequestFactory(jdkFactory);

        RestClient.Builder builder = RestClient.builder()
                .requestFactory(requestFactory)
                .baseUrl(baseUrl)
                .defaultHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                .defaultHeader(HttpHeaders.ACCEPT, MediaType.APPLICATION_JSON_VALUE);
        if (username != null && !username.isBlank()) {
            String raw = username + ":" + (password == null ? "" : password);
            String encoded = Base64.getEncoder().encodeToString(raw.getBytes(StandardCharsets.UTF_8));
            builder.defaultHeader(HttpHeaders.AUTHORIZATION, "Basic " + encoded);
        }
        return builder.build();
    }
}
