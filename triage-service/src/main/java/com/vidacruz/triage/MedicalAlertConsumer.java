package com.vidacruz.triage;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientResponseException;

@Component
class MedicalAlertConsumer {
    private final ObjectMapper json;
    private final WebClient client;
    private final String apiKey;

    MedicalAlertConsumer(ObjectMapper json,
                         WebClient.Builder builder,
                         @Value("${ALERT_WEBHOOK_URL:http://alert-receiver:8090/alerts}") String url,
                         @Value("${APP_API_KEY:local-dev-key}") String apiKey) {
        this.json = json;
        this.client = builder.baseUrl(url.replaceAll("/alerts$", "")).build();
        this.apiKey = apiKey;
    }

    @KafkaListener(topics = "triaje.eventos", groupId = "medical-alerts")
    void receive(String raw) {
        try {
            JsonNode event = json.readTree(raw);
            if (!"paciente_escalado".equals(event.path("tipo").asText())) {
                return;
            }
            String eventId = event.path("eventId").asText();
            if (eventId.isBlank()) {
                throw new IllegalArgumentException("Escalation event has no eventId");
            }
            client.post()
                    .uri("/alerts")
                    .header("X-API-Key", apiKey)
                    .header("Idempotency-Key", eventId)
                    .bodyValue(raw)
                    .retrieve()
                    .toBodilessEntity()
                    .block(java.time.Duration.ofSeconds(8));
        } catch (WebClientResponseException error) {
            if (error.getStatusCode().value() >= 400 && error.getStatusCode().value() < 500
                    && error.getStatusCode().value() != 429) {
                throw new NonRetryableAlertException("Medical alert rejected with HTTP "
                        + error.getStatusCode().value(), error);
            }
            throw new IllegalStateException("Medical alert delivery failed with HTTP "
                    + error.getStatusCode().value(), error);
        } catch (Exception error) {
            throw new IllegalStateException("Medical alert delivery failed", error);
        }
    }

}
