package com.vidacruz.triage;
import com.fasterxml.jackson.databind.*;import org.springframework.beans.factory.annotation.Value;import org.springframework.kafka.annotation.KafkaListener;import org.springframework.stereotype.Component;import org.springframework.web.reactive.function.client.WebClient;import reactor.util.retry.Retry;import java.time.Duration;
@Component class MedicalAlertConsumer {
 private final ObjectMapper json;private final WebClient client;private final String key;
 MedicalAlertConsumer(ObjectMapper json,WebClient.Builder builder,@Value("${ALERT_WEBHOOK_URL:http://alert-receiver:8090/alerts}")String url,@Value("${APP_API_KEY:local-dev-key}")String key){this.json=json;this.client=builder.baseUrl(url.replaceAll("/alerts$", "")).build();this.key=key;}
 @KafkaListener(topics="triaje.eventos",groupId="medical-alerts") void receive(String raw){try{JsonNode event=json.readTree(raw);if(!"paciente_escalado".equals(event.path("tipo").asText()))return;client.post().uri("/alerts").header("X-API-Key",key).bodyValue(raw).retrieve().toBodilessEntity().retryWhen(Retry.backoff(3,Duration.ofMillis(300)).filter(e->true)).block(Duration.ofSeconds(8));}catch(Exception e){throw new IllegalStateException("Medical alert delivery failed",e);}}
}
