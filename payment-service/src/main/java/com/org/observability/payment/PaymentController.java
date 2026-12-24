package com.org.observability.payment;

import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.util.UUID;

/** Uses only Micrometer's API, like order-service. That the metrics leave by OTLP is pure configuration. */
@RestController
class PaymentController {

    private static final BigDecimal LIMIT = new BigDecimal("1000");

    enum Result { APPROVED, DECLINED }

    record PaymentRequest(BigDecimal amount) {
    }

    record Payment(UUID id, BigDecimal amount, Result result) {
    }

    private final MeterRegistry registry;

    PaymentController(MeterRegistry registry) {
        this.registry = registry;
    }

    @PostMapping("/payments")
    Payment pay(@RequestBody PaymentRequest request) {
        Result result = request.amount().compareTo(LIMIT) <= 0 ? Result.APPROVED : Result.DECLINED;
        registry.counter("payments.processed", "result", result.name().toLowerCase()).increment();
        return new Payment(UUID.randomUUID(), request.amount(), result);
    }
}
