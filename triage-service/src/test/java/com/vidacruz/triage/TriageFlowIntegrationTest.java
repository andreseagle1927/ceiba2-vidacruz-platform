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
import java.time.OffsetDateTime;
import java.time.Duration;
import reactor.core.publisher.Mono;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import static org.assertj.core.api.Assertions.assertThat;

@EnabledIfEnvironmentVariable(named="CEIBA_COMPOSE_INTEGRATION",matches="true")
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={"APP_API_KEY=integration-key","ALERT_WEBHOOK_URL=http://127.0.0.1:1/alerts","triage.scan-interval=3600000","outbox.enabled=false"})
class TriageFlowIntegrationTest {
 @DynamicPropertySource static void properties(DynamicPropertyRegistry r){r.add("spring.r2dbc.url",()->"r2dbc:postgresql://"+System.getenv().getOrDefault("CEIBA_TEST_POSTGRES","localhost:5432")+"/triage");r.add("spring.r2dbc.username",()->"triage");r.add("spring.r2dbc.password",()->System.getenv().getOrDefault("DB_PASSWORD","triage"));r.add("spring.kafka.bootstrap-servers",()->System.getenv().getOrDefault("CEIBA_TEST_KAFKA","localhost:9094"));}
 @Autowired WebTestClient http; @Autowired DatabaseClient db;
 @Autowired VisitRepository visits;
 @Test void swaggerDocsArePublicButOperationsStillRequireApiKey(){
  http.get().uri("/docs/triage/swagger-ui.html").exchange().expectStatus().is3xxRedirection()
          .expectHeader().valueEquals("Location", "/docs/triage/swagger-ui/index.html");
  http.get().uri("/docs/triage/swagger-ui/index.html").exchange().expectStatus().isOk();
  http.get().uri("/docs/triage/v3/api-docs").exchange().expectStatus().isOk().expectBody().jsonPath("$.components.securitySchemes.ApiKeyAuth.name").isEqualTo("X-API-Key").jsonPath("$.paths['/triage/pacientes']").exists();
  http.get().uri("/triage/reportes/operacion?desde=2026-12-22T00:00:00Z&hasta=2026-12-23T00:00:00Z").exchange().expectStatus().isUnauthorized();
 }
 @Test void rejectsMissingAndFractionalRequiredNumericFieldsAndPropagatesCorrelationId(){
  HttpHeaders headers=new HttpHeaders();headers.setContentType(MediaType.APPLICATION_JSON);headers.set("X-API-Key","integration-key");headers.set("X-Correlation-ID","case-2026-12-22");
  Map<String,Object> valid=new LinkedHashMap<>();valid.put("nombreCompleto","Caso Validación");valid.put("edad",40);valid.put("frecuenciaCardiaca",72);valid.put("presionSistolica",120);valid.put("presionDiastolica",80);valid.put("spo2",99);valid.put("temperatura",36.5);valid.put("dolor",2);valid.put("gcs",15);valid.put("quejaPrincipal","Dolor");
  Map<String,Object> noAge=new LinkedHashMap<>(valid);noAge.remove("edad");http.post().uri("/triage/pacientes").headers(h->h.addAll(headers)).bodyValue(noAge).exchange().expectStatus().isBadRequest();
  Map<String,Object> noPain=new LinkedHashMap<>(valid);noPain.remove("dolor");http.post().uri("/triage/pacientes").headers(h->h.addAll(headers)).bodyValue(noPain).exchange().expectStatus().isBadRequest();
  Map<String,Object> nullAge=new LinkedHashMap<>(valid);nullAge.put("edad",null);http.post().uri("/triage/pacientes").headers(h->h.addAll(headers)).bodyValue(nullAge).exchange().expectStatus().isBadRequest();
  Map<String,Object> fractional=new LinkedHashMap<>(valid);fractional.put("dolor",2.5);http.post().uri("/triage/pacientes").headers(h->h.addAll(headers)).bodyValue(fractional).exchange().expectStatus().isBadRequest();
  Map created=http.post().uri("/triage/pacientes").headers(h->h.addAll(headers)).bodyValue(valid).exchange().expectStatus().isCreated().expectHeader().valueEquals("X-Correlation-ID","case-2026-12-22").expectBody(Map.class).returnResult().getResponseBody();
  UUID id=UUID.fromString(created.get("id").toString());String correlation=db.sql("SELECT payload->>'correlationId' AS cid FROM triage_outbox WHERE patient_id=:id").bind("id",id).map((r,m)->r.get("cid",String.class)).one().block();assertThat(correlation).isEqualTo("case-2026-12-22");
 }
 @Test void malformedJsonAndIdentifiersAreRejectedAndBusinessRoutesRequireAuthentication(){
  HttpHeaders headers=new HttpHeaders();headers.setContentType(MediaType.APPLICATION_JSON);headers.set("X-API-Key","integration-key");headers.set("X-Correlation-ID","invalid-http-payload");
  http.post().uri("/triage/pacientes").headers(h->h.setContentType(MediaType.APPLICATION_JSON)).bodyValue("{}").exchange().expectStatus().isUnauthorized();
  http.post().uri("/triage/pacientes").headers(h->h.addAll(headers)).bodyValue("{\"edad\":").exchange().expectStatus().isBadRequest();
  http.get().uri("/triage/pacientes/not-a-uuid").headers(h->h.addAll(headers)).exchange().expectStatus().isBadRequest();
  Long invalidWrites=db.sql("SELECT count(*) AS n FROM triage_outbox WHERE payload->>'correlationId'=:correlation")
          .bind("correlation","invalid-http-payload").map((r,m)->r.get("n",Long.class)).one().block();
  assertThat(invalidWrites).isZero();
 }
 @Test void registrationPersistsAuditOutboxAndReportUsesSql(){
  OffsetDateTime from=OffsetDateTime.now().minusMinutes(1);
  Map<String,Object> input=new LinkedHashMap<>();input.put("nombreCompleto","Caso Integración");input.put("edad",42);input.put("frecuenciaCardiaca",130);input.put("presionSistolica",180);input.put("presionDiastolica",110);input.put("spo2",97);input.put("temperatura",36.8);input.put("dolor",8);input.put("gcs",15);input.put("quejaPrincipal","Dolor torácico");
  HttpHeaders headers=new HttpHeaders();headers.setContentType(MediaType.APPLICATION_JSON);headers.set("X-API-Key","integration-key");Map created=http.post().uri("/triage/pacientes").headers(h->h.addAll(headers)).bodyValue(input).exchange().expectStatus().isCreated().expectBody(Map.class).returnResult().getResponseBody();
  assertThat(created).containsEntry("nivel","CRITICO").containsEntry("slaMinutos",5);
  UUID id=UUID.fromString(created.get("id").toString());Long count=db.sql("SELECT count(*) AS n FROM triage_visit WHERE id=:id").bind("id",id).map((r,m)->r.get("n",Long.class)).one().block();assertThat(count).isEqualTo(1L);
  Long audits=db.sql("SELECT count(*) AS n FROM triage_audit WHERE patient_id=:id").bind("id",id).map((r,m)->r.get("n",Long.class)).one().block();assertThat(audits).isEqualTo(1L);
  Long events=db.sql("SELECT count(*) AS n FROM triage_outbox WHERE patient_id=:id").bind("id",id).map((r,m)->r.get("n",Long.class)).one().block();assertThat(events).isEqualTo(1L);
  http.get().uri("/triage/pacientes/"+id).headers(h->h.addAll(headers)).exchange().expectStatus().isOk();
  OffsetDateTime to=OffsetDateTime.now().plusMinutes(1);
  http.get().uri(uri->uri.path("/triage/reportes/operacion").queryParam("desde",from).queryParam("hasta",to).build())
          .headers(h->h.addAll(headers)).exchange().expectStatus().isOk().expectBody(List.class)
          .value(rows->assertThat(rows).anySatisfy(row->{Map report=(Map)row;assertThat(report.get("total")).isInstanceOf(Number.class);assertThat((Map)report.get("porNivel")).containsEntry("CRITICO",1);}));
 }
 @Test void reportMatchesTheHourlySqlOracleAndKeepsAllFiveLevelBuckets(){
  List<Triage.Input> fixtures=List.of(
          new Triage.Input("Reporte E1",40,130,180,110,97,36.8,8,15,"Dolor torácico"),
          new Triage.Input("Reporte E2",40,95,150,95,91,37.0,4,15,"Disnea"),
          new Triage.Input("Reporte E3",40,88,130,85,98,38.2,6,15,"Fiebre"),
          new Triage.Input("Reporte E4",40,72,120,80,99,36.5,2,15,"Herida"),
          new Triage.Input("Reporte E5",40,70,115,75,99,36.4,0,15,"Renovación de recetario"));
  List<String> registrations=List.of("2026-10-29T14:00:00Z","2026-10-29T14:10:00Z","2026-10-29T14:20:00Z","2026-10-29T14:59:00Z","2026-10-29T15:00:00Z");
  List<String> consultations=Arrays.asList("2026-10-29T14:02:00Z","2026-10-29T14:22:00Z",null,null,null);
  for(int index=0;index<fixtures.size();index++){
   UUID id=visits.register(fixtures.get(index)).block().id();
   org.springframework.r2dbc.core.DatabaseClient.GenericExecuteSpec update=db.sql("UPDATE triage_visit SET registered_at=:registered,first_consult_at=:consult,state='ALTA' WHERE id=:id")
           .bind("id",id).bind("registered",OffsetDateTime.parse(registrations.get(index)));
   update=consultations.get(index)==null?update.bindNull("consult",OffsetDateTime.class):update.bind("consult",OffsetDateTime.parse(consultations.get(index)));
   assertThat(update.fetch().rowsUpdated().block()).isEqualTo(1L);
  }
  List<Map<String,Object>> rows=visits.report(OffsetDateTime.parse("2026-10-29T14:00:00Z"),OffsetDateTime.parse("2026-10-29T16:00:00Z")).block();
  assertThat(rows).hasSize(2);
  assertThat(rows.get(0).get("total")).isEqualTo(4L);
  assertThat((Map<String,Object>)rows.get(0).get("porNivel")).containsExactly(
          org.assertj.core.api.Assertions.entry("CRITICO",1L),org.assertj.core.api.Assertions.entry("URGENTE",1L),
          org.assertj.core.api.Assertions.entry("URGENTE_2",1L),org.assertj.core.api.Assertions.entry("NO_URGENTE",1L),
          org.assertj.core.api.Assertions.entry("NO_URGENTE_2",0L));
  assertThat(((Number)rows.get(0).get("esperaPromedioMinutos")).doubleValue()).isEqualTo(7.0);
  assertThat(((Number)rows.get(0).get("p95Minutos")).doubleValue()).isEqualTo(11.5);
  assertThat(rows.get(1).get("total")).isEqualTo(1L);
  assertThat(rows.get(1).get("esperaPromedioMinutos")).isNull();
  assertThat(rows.get(1).get("p95Minutos")).isNull();
 }
 @Test void invalidTransitionIsConflictAndDoesNotWriteAudit(){
  HttpHeaders headers=new HttpHeaders();headers.setContentType(MediaType.APPLICATION_JSON);headers.set("X-API-Key","integration-key");Map<String,Object> input=Map.of("nombreCompleto","Paciente válido","edad",22,"frecuenciaCardiaca",72,"presionSistolica",120,"presionDiastolica",80,"spo2",99,"temperatura",36.5,"dolor",2,"gcs",15,"quejaPrincipal","Herida");Map created=http.post().uri("/triage/pacientes").headers(h->h.addAll(headers)).bodyValue(input).exchange().expectStatus().isCreated().expectBody(Map.class).returnResult().getResponseBody();UUID id=UUID.fromString(created.get("id").toString());http.patch().uri("/triage/pacientes/"+id+"/estado").headers(h->h.addAll(headers)).bodyValue(Map.of("estado","ALTA")).exchange().expectStatus().isOk();http.patch().uri("/triage/pacientes/"+id+"/estado").headers(h->h.addAll(headers)).bodyValue(Map.of("estado","EN_CONSULTA")).exchange().expectStatus().isEqualTo(HttpStatus.CONFLICT);Long audits=db.sql("SELECT count(*) AS n FROM triage_audit WHERE patient_id=:id").bind("id",id).map((r,m)->r.get("n",Long.class)).one().block();assertThat(audits).isEqualTo(2L);Long firstConsult=db.sql("SELECT count(*) AS n FROM triage_visit WHERE id=:id AND first_consult_at IS NULL").bind("id",id).map((r,m)->r.get("n",Long.class)).one().block();assertThat(firstConsult).as("direct discharge must not set first_consult_at").isEqualTo(1L);
 }

 @Test void outboxClaimLeasePreventsDoubleClaimAndRetryReusesEventId(){
  Triage.Visit visit=visits.register(new Triage.Input("Outbox Lease Test",31,72,120,80,99,36.5,2,15,"Dolor" )).block();
  UUID firstToken=UUID.randomUUID(),secondToken=UUID.randomUUID();
  List<VisitRepository.OutboxItem> first=visits.claimOutbox(firstToken,1000).block();
  VisitRepository.OutboxItem claimed=first.stream().filter(e->e.patientId().equals(visit.id())).findFirst().orElseThrow();
  List<VisitRepository.OutboxItem> second=visits.claimOutbox(secondToken,1000).block();
  assertThat(second).noneMatch(e->e.eventId().equals(claimed.eventId()));
  first.stream().filter(e->!e.eventId().equals(claimed.eventId()))
          .forEach(e->visits.markPublished(e.eventId(),firstToken).block());
  assertThat(visits.markForRetry(claimed.eventId(),firstToken).block()).isEqualTo(1L);
  db.sql("UPDATE triage_outbox SET next_attempt_at=NOW() WHERE event_id=:id").bind("id",claimed.eventId()).fetch().rowsUpdated().block();
  VisitRepository.OutboxItem retried=visits.claimOutbox(secondToken,1000).block().stream()
          .filter(e->e.patientId().equals(visit.id())).findFirst().orElseThrow();
  assertThat(retried.eventId()).isEqualTo(claimed.eventId());
  assertThat(visits.markPublished(retried.eventId(),secondToken).block()).isEqualTo(1L);
 }

 @Test void slaEscalationPersistsOnceAndCreatesAuditedEventWithoutPatientData(){
  Triage.Visit visit=visits.register(new Triage.Input("Synthetic SLA Case",31,130,180,110,97,36.5,2,15,"Dolor" )).block();
  db.sql("UPDATE triage_visit SET registered_at=NOW()-interval '6 minutes' WHERE id=:id").bind("id",visit.id()).fetch().rowsUpdated().block();
  assertThat(visits.escalateDue().block()).isEqualTo(1L);
  assertThat(visits.escalateDue().block()).isZero();
  Triage.Visit escalated=visits.get(visit.id()).block();
  assertThat(escalated.escalado()).isTrue();
  assertThat(escalated.estado()).isEqualTo(Triage.State.REGISTRADO);
  Long audits=db.sql("SELECT count(*) AS n FROM triage_audit WHERE patient_id=:id AND event_type='paciente_escalado'").bind("id",visit.id()).map((r,m)->r.get("n",Long.class)).one().block();
  assertThat(audits).isEqualTo(1L);
  String payload=db.sql("SELECT payload::text AS p FROM triage_outbox WHERE patient_id=:id AND version=2").bind("id",visit.id()).map((r,m)->r.get("p",String.class)).one().block();
  assertThat(payload).contains("paciente_escalado","scheduler").doesNotContain("Synthetic SLA Case");
 }

 @Test void concurrentEscalationScansCreateOneAuditAndOutboxEvent(){
  Triage.Visit visit=visits.register(new Triage.Input("Concurrent SLA Case",33,130,180,110,97,36.5,2,15,"Dolor")).block();
  db.sql("UPDATE triage_visit SET registered_at=NOW()-interval '6 minutes' WHERE id=:id").bind("id",visit.id()).fetch().rowsUpdated().block();
  reactor.util.function.Tuple2<Long,Long> results=Mono.zip(
          Mono.defer(visits::escalateDue), Mono.defer(visits::escalateDue)).block(Duration.ofSeconds(10));
  assertThat(results).isNotNull();
  assertThat(results.getT1()+results.getT2()).isEqualTo(1L);
  Long audits=db.sql("SELECT count(*) AS n FROM triage_audit WHERE patient_id=:id AND event_type='paciente_escalado'")
          .bind("id",visit.id()).map((r,m)->r.get("n",Long.class)).one().block();
  Long events=db.sql("SELECT count(*) AS n FROM triage_outbox WHERE patient_id=:id AND payload->>'tipo'='paciente_escalado'")
          .bind("id",visit.id()).map((r,m)->r.get("n",Long.class)).one().block();
  assertThat(audits).isEqualTo(1L);
  assertThat(events).isEqualTo(1L);
 }
}
