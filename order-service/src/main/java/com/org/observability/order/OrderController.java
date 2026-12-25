package com.org.observability.order;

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
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.UUID;

@RestController
class OrderController {

    record OrderRequest(String product, int quantity) {
    }

    record Order(UUID id, String product, int quantity) {
    }

    private static final Logger log = LoggerFactory.getLogger(OrderController.class);

    private final JdbcClient jdbc;
    private final Counter ordersAccepted;

    OrderController(JdbcClient jdbc, MeterRegistry registry) {
        this.jdbc = jdbc;
        ordersAccepted = Counter.builder("orders.accepted")
                .description("Orders accepted since the start")
                .register(registry);
    }

    @PostMapping("/orders")
    @ResponseStatus(HttpStatus.CREATED)
    Order create(@RequestBody OrderRequest request) {
        if (request.quantity() < 1) {
            log.atWarn().addKeyValue("quantity", request.quantity()).log("Order rejected");
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "quantity must be at least 1");
        }
        Order order = new Order(UUID.randomUUID(), request.product(), request.quantity());
        jdbc.sql("INSERT INTO orders (id, product, quantity) VALUES (?, ?, ?)")
                .params(order.id(), order.product(), order.quantity())
                .update();
        ordersAccepted.increment();
        log.atInfo().addKeyValue("orderId", order.id()).addKeyValue("quantity", order.quantity()).log("Order accepted");
        return order;
    }

    /** The newest 20. */
    @GetMapping("/orders")
    List<Order> newest() {
        return jdbc.sql("SELECT id, product, quantity FROM orders ORDER BY created_at DESC LIMIT 20")
                .query(Order.class)
                .list();
    }
}
