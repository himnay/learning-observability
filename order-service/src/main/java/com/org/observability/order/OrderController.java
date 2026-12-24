package com.org.observability.order;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.UUID;

@RestController
class OrderController {

    record OrderRequest(String product, int quantity) {
    }

    record Order(UUID id, String product, int quantity) {
    }

    private final Counter ordersAccepted;

    OrderController(MeterRegistry registry) {
        ordersAccepted = Counter.builder("orders.accepted")
                .description("Orders accepted since the start")
                .register(registry);
    }

    @PostMapping("/orders")
    @ResponseStatus(HttpStatus.CREATED)
    Order create(@RequestBody OrderRequest request) {
        if (request.quantity() < 1) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "quantity must be at least 1");
        }
        ordersAccepted.increment();
        return new Order(UUID.randomUUID(), request.product(), request.quantity());
    }
}
