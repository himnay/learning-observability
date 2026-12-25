package com.org.observability.payment;

import com.sun.net.httpserver.HttpServer;
import io.opentelemetry.proto.collector.metrics.v1.ExportMetricsServiceRequest;
import io.opentelemetry.proto.common.v1.KeyValue;
import io.opentelemetry.proto.metrics.v1.Metric;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.web.client.RestClient;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/** A small HTTP server takes the place of Prometheus and keeps what the service sends. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = "LOG_DIR=target/logs")
@Testcontainers
class PaymentMetricsTest {

    private static final BlockingQueue<ExportMetricsServiceRequest> RECEIVED = new LinkedBlockingQueue<>();
    private static HttpServer receiver;

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18");

    @LocalServerPort
    int port;

    @DynamicPropertySource
    static void sendToReceiver(DynamicPropertyRegistry properties) throws IOException {
        receiver = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        receiver.createContext("/v1/metrics", exchange -> {
            RECEIVED.add(ExportMetricsServiceRequest.parseFrom(exchange.getRequestBody()));
            exchange.sendResponseHeaders(200, -1);
            exchange.close();
        });
        receiver.start();
        properties.add("management.otlp.metrics.export.url",
                () -> "http://localhost:" + receiver.getAddress().getPort() + "/v1/metrics");
        properties.add("management.otlp.metrics.export.step", () -> "1s");
    }

    @AfterAll
    static void stopReceiver() {
        receiver.stop(0);
    }

    @Test
    void sendsRequestsAndPaymentsByOtlp() throws InterruptedException {
        RestClient client = RestClient.create("http://localhost:" + port);
        assertThat(pay(client, "20")).contains("APPROVED");
        assertThat(pay(client, "5000")).contains("DECLINED");

        assertThat(client.get().uri("/payments").retrieve().body(String.class)).contains("APPROVED", "DECLINED");

        ExportMetricsServiceRequest request = nextRequestWithBothResults();

        assertThat(request.getResourceMetrics(0).getResource().getAttributesList())
                .extracting(KeyValue::getKey).contains("service.name", "service.instance.id");
        assertThat(metric(request, "payments.processed").getSum().getDataPointsList())
                .allMatch(point -> point.getAsDouble() == 1.0);
        assertThat(metric(request, "hikaricp.connections.idle").getGauge().getDataPointsCount()).isEqualTo(1);
        // Milliseconds here would mean other metric names in Prometheus, and an empty dashboard.
        assertThat(metric(request, "http.server.requests").getUnit()).isEqualTo("seconds");
    }

    private static String pay(RestClient client, String amount) {
        return client.post().uri("/payments").contentType(MediaType.APPLICATION_JSON)
                .body("{\"amount\":" + amount + "}")
                .retrieve().body(String.class);
    }

    /** The service sends every second, so a delivery can fall between the two payments. */
    private static ExportMetricsServiceRequest nextRequestWithBothResults() throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(15);
        while (System.nanoTime() < deadline) {
            ExportMetricsServiceRequest request = RECEIVED.poll(1, TimeUnit.SECONDS);
            if (request != null && metrics(request).stream().anyMatch(metric ->
                    metric.getName().equals("payments.processed") && metric.getSum().getDataPointsCount() == 2)) {
                return request;
            }
        }
        throw new AssertionError("No request with both payment results within 15 seconds");
    }

    private static Metric metric(ExportMetricsServiceRequest request, String name) {
        return metrics(request).stream().filter(metric -> metric.getName().equals(name)).findFirst().orElseThrow();
    }

    private static List<Metric> metrics(ExportMetricsServiceRequest request) {
        return request.getResourceMetrics(0).getScopeMetrics(0).getMetricsList();
    }
}
