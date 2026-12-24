package com.org.observability.order;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.MediaType;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class OrderMetricsTest {

    @LocalServerPort
    int port;

    @Test
    void prometheusEndpointShowsRequestsAndOrders() {
        RestClient client = RestClient.create("http://localhost:" + port);

        order(client, 2);
        assertThatThrownBy(() -> order(client, 0)).isInstanceOf(HttpClientErrorException.BadRequest.class);

        String metrics = client.get().uri("/actuator/prometheus").retrieve().body(String.class);
        assertThat(metrics.lines())
                .contains("orders_accepted_total{application=\"order-service\"} 1.0")
                .anyMatch(line -> line.startsWith("http_server_requests_seconds_count{")
                        && line.contains("status=\"201\"") && line.contains("uri=\"/orders\""))
                .anyMatch(line -> line.startsWith("http_server_requests_seconds_bucket{"));
    }

    private static void order(RestClient client, int quantity) {
        client.post().uri("/orders").contentType(MediaType.APPLICATION_JSON)
                .body("{\"product\":\"book\",\"quantity\":" + quantity + "}")
                .retrieve().toBodilessEntity();
    }
}
