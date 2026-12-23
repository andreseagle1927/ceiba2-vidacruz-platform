package com.vidacruz.assistant;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.reactive.server.WebTestClient;
import java.util.*;
import java.util.concurrent.TimeUnit;
import static org.assertj.core.api.Assertions.assertThat;

@EnabledIfEnvironmentVariable(named="CEIBA_COMPOSE_INTEGRATION",matches="true")
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={"APP_API_KEY=integration-key","LLM_API_KEY=integration-placeholder-key","assistant.llm.enabled=false","assistant.kafka.group-id=assistant-integration-test"})
class AssistantFlowIntegrationTest {
 @DynamicPropertySource static void properties(DynamicPropertyRegistry r){r.add("spring.kafka.bootstrap-servers",()->System.getenv().getOrDefault("CEIBA_TEST_KAFKA","localhost:9094"));r.add("spring.data.redis.host",()->System.getenv().getOrDefault("CEIBA_TEST_REDIS_HOST","localhost"));r.add("spring.data.redis.port",()->System.getenv().getOrDefault("CEIBA_TEST_REDIS_PORT","6379"));}
 @Autowired WebTestClient http;@Autowired KafkaTemplate<String,String> kafka;@Autowired ObjectMapper json;
 @Test void swaggerDocsArePublicButAssistantOperationsStillRequireApiKey(){
  http.get().uri("/docs/assistant/swagger-ui.html").exchange().expectStatus().is3xxRedirection()
          .expectHeader().valueEquals("Location", "/docs/assistant/swagger-ui/index.html");
  http.get().uri("/docs/assistant/swagger-ui/index.html").exchange().expectStatus().isOk();
  http.get().uri("/docs/assistant/v3/api-docs").exchange().expectStatus().isOk().expectBody().jsonPath("$.components.securitySchemes.ApiKeyAuth.name").isEqualTo("X-API-Key").jsonPath("$.paths['/asistente/consulta']").exists();
  http.get().uri("/asistente/estado-urgencias").exchange().expectStatus().isUnauthorized();
 }
 @Test void noProtocolAbstainsWithoutProviderAndMatchedQuestionUsesUnavailableFallback(){http.post().uri("/asistente/consulta").header("X-API-Key","integration-key").bodyValue(Map.of("pregunta","¿Cuál es el tratamiento de primera línea para la diabetes tipo 2?" )).exchange().expectStatus().isOk().expectBody().jsonPath("$.respuesta").isEqualTo("No existe protocolo disponible").jsonPath("$.fuentes.length()").isEqualTo(0);http.post().uri("/asistente/consulta").header("X-API-Key","integration-key").bodyValue(Map.of("pregunta","¿Cuándo se administra el primer antibiótico en sepsis?")).exchange().expectStatus().is5xxServerError();}
 @Test void kafkaEventsAdjustRedisCountsAndIgnoreStaleReplays() throws Exception {String patient=UUID.randomUUID().toString();Map<String,Object> registered=Map.of("schemaVersion",1,"eventId",UUID.randomUUID().toString(),"pacienteId",patient,"version",1,"tipo","paciente_registrado","nivel","URGENTE","estado","REGISTRADO","escalado",false,"ocurridoEn",java.time.Instant.now().toString());kafka.send("triaje.eventos",patient,json.writeValueAsString(registered)).get(5,TimeUnit.SECONDS);awaitCount("URGENTE",1);Map<String,Object> alta=new HashMap<>(registered);alta.put("eventId",UUID.randomUUID().toString());alta.put("version",2);alta.put("tipo","paciente_alta");alta.put("estado","ALTA");kafka.send("triaje.eventos",patient,json.writeValueAsString(alta)).get(5,TimeUnit.SECONDS);awaitCount("URGENTE",0);kafka.send("triaje.eventos",patient,json.writeValueAsString(registered)).get(5,TimeUnit.SECONDS);Thread.sleep(500);Map response=http.get().uri("/asistente/estado-urgencias").header("X-API-Key","integration-key").exchange().expectStatus().isOk().expectBody(Map.class).returnResult().getResponseBody();assertThat(response.get("URGENTE")).isEqualTo(0);}
 private void awaitCount(String level,int expected) throws InterruptedException {long end=System.nanoTime()+TimeUnit.SECONDS.toNanos(10);while(System.nanoTime()<end){Map response=http.get().uri("/asistente/estado-urgencias").header("X-API-Key","integration-key").exchange().expectStatus().isOk().expectBody(Map.class).returnResult().getResponseBody();if(Integer.parseInt(response.get(level).toString())==expected)return;Thread.sleep(100);}throw new AssertionError("Redis projection did not converge for "+level);}
}
