package com.org.observability.shipping;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/** Uses only Micrometer's API, like the other services. That the metrics go to Dynatrace is pure configuration. */
@RestController
class ShipmentController {

    record ShipmentRequest(String product, String country) {
    }

    record Shipment(UUID id, String product, String country) {
    }

    private static final Logger log = LoggerFactory.getLogger(ShipmentController.class);

    private final JdbcClient jdbc;
    private final Counter shipmentsSent;

    ShipmentController(JdbcClient jdbc, MeterRegistry registry) {
        this.jdbc = jdbc;
        shipmentsSent = Counter.builder("shipments.sent")
                .description("Shipments sent since the start")
                .register(registry);
    }

    @PostMapping("/shipments")
    @ResponseStatus(HttpStatus.CREATED)
    Shipment send(@RequestBody ShipmentRequest request) {
        Shipment shipment = new Shipment(UUID.randomUUID(), request.product(), request.country());
        jdbc.sql("INSERT INTO shipments (id, product, country) VALUES (?, ?, ?)")
                .params(shipment.id(), shipment.product(), shipment.country())
                .update();
        shipmentsSent.increment();
        log.atInfo().addKeyValue("shipmentId", shipment.id()).addKeyValue("country", shipment.country()).log("Shipment sent");
        return shipment;
    }

    /** The newest 20. */
    @GetMapping("/shipments")
    List<Shipment> newest() {
        return jdbc.sql("SELECT id, product, country FROM shipments ORDER BY created_at DESC LIMIT 20")
                .query(Shipment.class)
                .list();
    }
}
