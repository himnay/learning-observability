package com.org.observability.payment;

import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.event.Level;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/** Uses only Micrometer's API, like order-service. That the metrics leave by OTLP is pure configuration. */
@RestController
class PaymentController {

    private static final Logger log = LoggerFactory.getLogger(PaymentController.class);
    private static final BigDecimal LIMIT = new BigDecimal("1000");

    enum Result { APPROVED, DECLINED }

    record PaymentRequest(BigDecimal amount) {
    }

    record Payment(UUID id, BigDecimal amount, Result result) {
    }

    private final JdbcClient jdbc;
    private final MeterRegistry registry;

    PaymentController(JdbcClient jdbc, MeterRegistry registry) {
        this.jdbc = jdbc;
        this.registry = registry;
    }

    @PostMapping("/payments")
    Payment pay(@RequestBody PaymentRequest request) {
        Result result = request.amount().compareTo(LIMIT) <= 0 ? Result.APPROVED : Result.DECLINED;
        Payment payment = new Payment(UUID.randomUUID(), request.amount(), result);
        jdbc.sql("INSERT INTO payments (id, amount, result) VALUES (?, ?, ?)")
                .params(payment.id(), payment.amount(), result.name())
                .update();
        registry.counter("payments.processed", "result", result.name().toLowerCase()).increment();
        log.atLevel(result == Result.APPROVED ? Level.INFO : Level.WARN)
                .addKeyValue("paymentId", payment.id())
                .addKeyValue("amount", payment.amount())
                .addKeyValue("result", result)
                .log("Payment processed");
        return payment;
    }

    /** The newest 20. */
    @GetMapping("/payments")
    List<Payment> newest() {
        return jdbc.sql("SELECT id, amount, result FROM payments ORDER BY created_at DESC LIMIT 20")
                .query(Payment.class)
                .list();
    }
}
