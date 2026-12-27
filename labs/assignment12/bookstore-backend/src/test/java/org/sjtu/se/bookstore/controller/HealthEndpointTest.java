package org.sjtu.se.bookstore.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.sjtu.se.bookstore.HttpIntegrationTest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import static org.assertj.core.api.Assertions.assertThat;

@HttpIntegrationTest
class HealthEndpointTest {

    @LocalServerPort
    int port;

    @Autowired
    ObjectMapper mapper;

    private final HttpClient client = HttpClient.newHttpClient();

    @Test
    void healthEndpointIsPublicAndReportsDatabaseStatus() throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/health")).build();
        HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());

        assertThat(response.statusCode()).isEqualTo(200);
        JsonNode root = mapper.readTree(response.body());
        assertThat(root.path("status").asText()).isEqualTo("UP");
        assertThat(root.path("service").asText()).isEqualTo("bookstore-backend");
        assertThat(root.path("mysql").path("status").asText()).isEqualTo("UP");
        assertThat(root.path("redis").path("status").asText()).isEqualTo("BYPASS");
    }
}
