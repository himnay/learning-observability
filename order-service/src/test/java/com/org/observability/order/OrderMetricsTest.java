package com.org.observability.order;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.MediaType;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = "LOG_DIR=target/logs")
@Testcontainers
class OrderMetricsTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18");

    @LocalServerPort
    int port;

    @Test
    void showsRequestsOrdersAndConnectionsAndWritesTheLogFile() throws IOException {
        RestClient client = RestClient.create("http://localhost:" + port);

        order(client, 2);
        assertThatThrownBy(() -> order(client, 0)).isInstanceOf(HttpClientErrorException.BadRequest.class);

        assertThat(client.get().uri("/orders").retrieve().body(String.class))
                .contains("\"product\":\"book\",\"quantity\":2");

        String metrics = client.get().uri("/actuator/prometheus").retrieve().body(String.class);
        assertThat(metrics.lines())
                .contains("orders_accepted_total{application=\"order-service\"} 1.0")
                .anyMatch(line -> line.startsWith("http_server_requests_seconds_count{")
                        && line.contains("status=\"201\"") && line.contains("uri=\"/orders\""))
                .anyMatch(line -> line.startsWith("http_server_requests_seconds_bucket{"))
                .anyMatch(line -> line.startsWith("hikaricp_connections_idle{") && line.contains("pool=\"order-pool\""));

        // one line of JSON for each log event
        assertThat(Files.readAllLines(Path.of("target/logs/order-service.log")))
                .allMatch(line -> line.startsWith("{\"@timestamp\":") && line.endsWith("}"))
                .anyMatch(line -> line.contains("\"message\":\"Order accepted\"") && line.contains("\"quantity\":2")
                        && line.contains("\"orderId\":\"") && line.contains("\"service\":\"order-service\""));
    }

    private static void order(RestClient client, int quantity) {
        client.post().uri("/orders").contentType(MediaType.APPLICATION_JSON)
                .body("{\"product\":\"book\",\"quantity\":" + quantity + "}")
                .retrieve().toBodilessEntity();
    }
}
