package com.vidacruz.triage;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.springframework.http.*;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import java.util.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import static org.assertj.core.api.Assertions.assertThat;

@EnabledIfEnvironmentVariable(named="CEIBA_COMPOSE_INTEGRATION",matches="true")
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={"APP_API_KEY=integration-key","ALERT_WEBHOOK_URL=http://127.0.0.1:1/alerts","triage.scan-interval=3600000"})
class TriageFlowIntegrationTest {
 @DynamicPropertySource static void properties(DynamicPropertyRegistry r){r.add("spring.r2dbc.url",()->"r2dbc:postgresql://localhost:5432/triage");r.add("spring.r2dbc.username",()->"triage");r.add("spring.r2dbc.password",()->System.getenv().getOrDefault("DB_PASSWORD","triage"));r.add("spring.kafka.bootstrap-servers",()->"localhost:9094");}
 @Autowired WebTestClient http; @Autowired DatabaseClient db;
 @Test void registrationPersistsAuditOutboxAndReportUsesSql(){
  Map<String,Object> input=new LinkedHashMap<>();input.put("nombreCompleto","Caso Integración");input.put("edad",42);input.put("frecuenciaCardiaca",130);input.put("presionSistolica",180);input.put("presionDiastolica",110);input.put("spo2",97);input.put("temperatura",36.8);input.put("dolor",8);input.put("gcs",15);input.put("quejaPrincipal","Dolor torácico");
  HttpHeaders headers=new HttpHeaders();headers.setContentType(MediaType.APPLICATION_JSON);headers.set("X-API-Key","integration-key");Map created=http.post().uri("/triage/pacientes").headers(h->h.addAll(headers)).bodyValue(input).exchange().expectStatus().isCreated().expectBody(Map.class).returnResult().getResponseBody();
  assertThat(created).containsEntry("nivel","CRITICO").containsEntry("slaMinutos",5);
  UUID id=UUID.fromString(created.get("id").toString());Long count=db.sql("SELECT count(*) AS n FROM triage_visit WHERE id=:id").bind("id",id).map((r,m)->r.get("n",Long.class)).one().block();assertThat(count).isEqualTo(1L);
  Long audits=db.sql("SELECT count(*) AS n FROM triage_audit WHERE patient_id=:id").bind("id",id).map((r,m)->r.get("n",Long.class)).one().block();assertThat(audits).isEqualTo(1L);
  Long events=db.sql("SELECT count(*) AS n FROM triage_outbox WHERE patient_id=:id").bind("id",id).map((r,m)->r.get("n",Long.class)).one().block();assertThat(events).isEqualTo(1L);
  http.get().uri("/triage/pacientes/"+id).headers(h->h.addAll(headers)).exchange().expectStatus().isOk();
 }
 @Test void invalidTransitionIsConflictAndDoesNotWriteAudit(){
  HttpHeaders headers=new HttpHeaders();headers.setContentType(MediaType.APPLICATION_JSON);headers.set("X-API-Key","integration-key");Map<String,Object> input=Map.of("nombreCompleto","Paciente válido","edad",22,"frecuenciaCardiaca",72,"presionSistolica",120,"presionDiastolica",80,"spo2",99,"temperatura",36.5,"dolor",2,"gcs",15,"quejaPrincipal","Herida");Map created=http.post().uri("/triage/pacientes").headers(h->h.addAll(headers)).bodyValue(input).exchange().expectStatus().isCreated().expectBody(Map.class).returnResult().getResponseBody();UUID id=UUID.fromString(created.get("id").toString());http.patch().uri("/triage/pacientes/"+id+"/estado").headers(h->h.addAll(headers)).bodyValue(Map.of("estado","ALTA")).exchange().expectStatus().isOk();http.patch().uri("/triage/pacientes/"+id+"/estado").headers(h->h.addAll(headers)).bodyValue(Map.of("estado","EN_CONSULTA")).exchange().expectStatus().isEqualTo(HttpStatus.CONFLICT);Long audits=db.sql("SELECT count(*) AS n FROM triage_audit WHERE patient_id=:id").bind("id",id).map((r,m)->r.get("n",Long.class)).one().block();assertThat(audits).isEqualTo(2L);
 }
}
