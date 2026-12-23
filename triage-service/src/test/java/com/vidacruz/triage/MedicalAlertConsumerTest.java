package com.vidacruz.triage;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.reactive.function.client.WebClient;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class MedicalAlertConsumerTest {
    private HttpServer server;
    private final AtomicInteger status = new AtomicInteger(202);
    private final AtomicInteger requests = new AtomicInteger();
    private final AtomicReference<String> idempotencyKey = new AtomicReference<>();
    private final AtomicReference<String> apiKey = new AtomicReference<>();
    private MedicalAlertConsumer consumer;

    @BeforeEach
    void startReceiver() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/alerts", exchange -> {
            requests.incrementAndGet();
            idempotencyKey.set(exchange.getRequestHeaders().getFirst("Idempotency-Key"));
            apiKey.set(exchange.getRequestHeaders().getFirst("X-API-Key"));
            exchange.getRequestBody().readAllBytes();
            exchange.sendResponseHeaders(status.get(), -1);
            exchange.close();
        });
        server.start();
        String url = "http://127.0.0.1:" + server.getAddress().getPort() + "/alerts";
        consumer = new MedicalAlertConsumer(new ObjectMapper(), WebClient.builder(), url, "test-key");
    }

    @AfterEach
    void stopReceiver() { server.stop(0); }

    @Test
    void sendsEscalationWithMatchingIdempotencyAndAuthenticationHeaders() {
        consumer.receive(escalation("paciente_escalado"));
        assertEquals(1, requests.get());
        assertEquals("test-key", apiKey.get());
        assertEquals("event-123", idempotencyKey.get());
    }

    @Test
    void ignoresNonEscalationEvents() {
        consumer.receive("{\"tipo\":\"paciente_registrado\",\"eventId\":\"event-123\"}");
        assertEquals(0, requests.get());
    }

    @Test
    void classifiesPermanentClientErrorsAsNonRetryable() {
        status.set(400);
        assertThrows(NonRetryableAlertException.class, () -> consumer.receive(escalation("paciente_escalado")));
    }

    @Test
    void classifiesRateLimitAsRetryable() {
        status.set(429);
        assertThrows(IllegalStateException.class, () -> consumer.receive(escalation("paciente_escalado")));
    }

    @Test
    void redeliveryAfterTransientServerErrorCanSucceedWithTheSameIdempotencyKey() {
        status.set(503);
        String event = escalation("paciente_escalado");
        assertThrows(IllegalStateException.class, () -> consumer.receive(event));
        status.set(202);
        assertDoesNotThrow(() -> consumer.receive(event));
        assertEquals(2, requests.get());
        assertEquals("test-key", apiKey.get());
        assertEquals("event-123", idempotencyKey.get());
    }

    private static String escalation(String type) {
        return "{\"schemaVersion\":1,\"eventId\":\"event-123\",\"pacienteId\":\"patient-123\","
                + "\"version\":2,\"tipo\":\"" + type + "\",\"nivel\":\"CRITICO\","
                + "\"estado\":\"REGISTRADO\",\"escalado\":true,\"ocurridoEn\":\"2026-12-22T20:00:00Z\"}";
    }
}
