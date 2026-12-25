package com.org.observability.shipping;

import com.sun.net.httpserver.HttpServer;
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
import java.nio.charset.StandardCharsets;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;

import static org.assertj.core.api.Assertions.assertThat;

/** A small HTTP server takes the place of Dynatrace and keeps the lines that the service sends. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = "LOG_DIR=target/logs")
@Testcontainers
class ShippingMetricsTest {

    private static final BlockingQueue<String> LINES = new LinkedBlockingQueue<>();
    private static volatile String authorization;
    private static HttpServer receiver;

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18");

    @LocalServerPort
    int port;

    @DynamicPropertySource
    static void sendToReceiver(DynamicPropertyRegistry properties) throws IOException {
        receiver = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        receiver.createContext("/api/v2/metrics/ingest", exchange -> {
            authorization = exchange.getRequestHeaders().getFirst("Authorization");
            new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8).lines().forEach(LINES::add);
            byte[] answer = "{\"linesOk\":1,\"linesInvalid\":0,\"error\":null}".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(202, answer.length);
            exchange.getResponseBody().write(answer);
            exchange.close();
        });
        receiver.start();
        properties.add("management.dynatrace.metrics.export.enabled", () -> "true");
        properties.add("management.dynatrace.metrics.export.uri",
                () -> "http://localhost:" + receiver.getAddress().getPort() + "/api/v2/metrics/ingest");
        properties.add("management.dynatrace.metrics.export.api-token", () -> "test-token");
        properties.add("management.dynatrace.metrics.export.step", () -> "1s");
    }

    @AfterAll
    static void stopReceiver() {
        receiver.stop(0);
    }

    @Test
    void sendsShipmentsAndConnectionsToDynatrace() throws InterruptedException {
        RestClient client = RestClient.create("http://localhost:" + port);
        client.post().uri("/shipments")
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"product\":\"book\",\"country\":\"DE\"}")
                .retrieve().toBodilessEntity();
        assertThat(client.get().uri("/shipments").retrieve().body(String.class)).contains("\"country\":\"DE\"");

        // delta=1: only the change since the last delivery, not the total
        assertThat(nextLine(line -> line.startsWith("shop.shipments.sent,") && line.contains("count,delta=1")))
                .contains("application=shipping-service");
        assertThat(nextLine(line -> line.startsWith("shop.hikaricp.connections.idle,")))
                .contains("pool=shipping-pool");
        assertThat(authorization).isEqualTo("Api-Token test-token");
    }

    private static String nextLine(Predicate<String> wanted) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(15);
        while (System.nanoTime() < deadline) {
            String line = LINES.poll(1, TimeUnit.SECONDS);
            if (line != null && wanted.test(line)) {
                return line;
            }
        }
        throw new AssertionError("The expected line didn't arrive within 15 seconds");
    }
}
