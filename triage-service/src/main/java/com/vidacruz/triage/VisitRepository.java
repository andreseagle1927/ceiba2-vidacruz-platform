package com.vidacruz.triage;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.UUID;

@Repository
class VisitRepository {
    private final DatabaseClient db;
    private final ObjectMapper json;
    private final TriageMetrics metrics;

    VisitRepository(DatabaseClient db, ObjectMapper json, TriageMetrics metrics) {
        this.db = db;
        this.json = json;
        this.metrics = metrics;
    }

    @Transactional
    Mono<Triage.Visit> register(Triage.Input patient) {
        return register(patient, UUID.randomUUID().toString());
    }

    @Transactional
    Mono<Triage.Visit> register(Triage.Input patient, String correlationId) {
        try {
            Triage.validate(patient);
            Instant now = Instant.now();
            Triage.Level level = Triage.classify(patient);
            int sla = slaFor(level);
            UUID id = UUID.randomUUID();
            UUID eventId = UUID.randomUUID();
            Triage.Visit visit = new Triage.Visit(id, patient, level, sla, Triage.State.REGISTRADO,
                    now, now, null, false, 1);
            Triage.Event event = new Triage.Event(eventId, id, 1, "paciente_registrado", level,
                    Triage.State.REGISTRADO, false, now, correlationId);
            String patientJson = json.writeValueAsString(patient);
            String eventJson = json.writeValueAsString(event);

            return db.sql("""
                            INSERT INTO triage_visit
                              (id,patient,level,sla_minutes,state,registered_at,state_at,escalated,version)
                            VALUES (:id,CAST(:patient AS jsonb),:level,:sla,'REGISTRADO',:now,:now,false,1)
                            """)
                    .bind("id", id).bind("patient", patientJson).bind("level", level.name())
                    .bind("sla", sla).bind("now", now).fetch().rowsUpdated()
                    .then(insertAudit(eventId, id, now, null, Triage.State.REGISTRADO,
                            "paciente_registrado", false, false, 1))
                    .then(insertOutbox(eventId, id, 1, eventJson, now))
                    .thenReturn(visit)
                    .doOnSuccess(saved -> metrics.classificationCommitted(saved.nivel()));
        } catch (JsonProcessingException error) {
            return Mono.error(new IllegalStateException("Could not encode triage event", error));
        }
    }

    Mono<Triage.Visit> get(UUID id) {
        return db.sql("""
                        SELECT id,patient,level,sla_minutes,state,registered_at,state_at,
                               first_consult_at,escalated,version
                        FROM triage_visit WHERE id=:id
                        """)
                .bind("id", id)
                .map((row, metadata) -> {
                    try {
                        String patient = row.get("patient", String.class);
                        return new Triage.Visit(
                                row.get("id", UUID.class), json.readValue(patient, Triage.Input.class),
                                Triage.Level.valueOf(row.get("level", String.class)),
                                row.get("sla_minutes", Integer.class),
                                Triage.State.valueOf(row.get("state", String.class)),
                                instant(row, "registered_at"), instant(row, "state_at"),
                                optionalInstant(row, "first_consult_at"),
                                row.get("escalated", Boolean.class), row.get("version", Long.class));
                    } catch (JsonProcessingException error) {
                        throw new IllegalStateException("Could not decode stored patient", error);
                    }
                })
                .one()
                .switchIfEmpty(Mono.error(new NoSuchElementException("Paciente no encontrado")));
    }

    Mono<Long> escalateDue() {
        String sql = """
                WITH due AS (
                    SELECT id FROM triage_visit
                    WHERE state='REGISTRADO' AND escalated=false
                      AND registered_at + sla_minutes * interval '1 minute' < NOW()
                    ORDER BY registered_at, id
                    FOR UPDATE SKIP LOCKED
                    LIMIT 100
                ), changed AS (
                    UPDATE triage_visit visit
                    SET escalated=true, version=version+1
                    FROM due
                    WHERE visit.id=due.id AND visit.state='REGISTRADO' AND visit.escalated=false
                    RETURNING visit.id,visit.level,visit.state,visit.version,gen_random_uuid() AS event_id
                ), audit AS (
                    INSERT INTO triage_audit
                      (event_id,patient_id,occurred_at,previous_state,new_state,event_type,
                       previous_escalated,new_escalated,version)
                    SELECT event_id,id,NOW(),'REGISTRADO','REGISTRADO','paciente_escalado',false,true,version
                    FROM changed
                    RETURNING patient_id,version
                ), inserted AS (
                    INSERT INTO triage_outbox(event_id,patient_id,version,payload,created_at)
                    SELECT changed.event_id,changed.id,changed.version,
                           jsonb_build_object('schemaVersion',1,'eventId',changed.event_id,
                             'pacienteId',changed.id,'version',changed.version,
                             'tipo','paciente_escalado','nivel',changed.level,
                             'estado',changed.state,'escalado',true,'ocurridoEn',NOW(),
                             'correlationId','scheduler'),NOW()
                    FROM changed JOIN audit ON audit.patient_id=changed.id AND audit.version=changed.version
                    RETURNING patient_id,version
                )
                SELECT changed.level,count(*) AS total
                FROM inserted JOIN changed
                  ON inserted.patient_id=changed.id AND inserted.version=changed.version
                GROUP BY changed.level
                """;
        return db.sql(sql).map((row, metadata) -> Map.entry(
                        Triage.Level.valueOf(row.get("level", String.class)), row.get("total", Long.class)))
                .all().collectList()
                .map(counts -> {
                    counts.forEach(entry -> metrics.escalationsCommitted(entry.getKey(), entry.getValue()));
                    return counts.stream().mapToLong(Map.Entry::getValue).sum();
                });
    }

    Mono<List<OutboxItem>> claimOutbox(UUID claimToken, int batchSize) {
        String sql = """
                WITH candidates AS (
                    SELECT event.event_id
                    FROM triage_outbox event
                    WHERE event.published_at IS NULL
                      AND event.next_attempt_at <= NOW()
                      AND (event.lease_until IS NULL OR event.lease_until < NOW())
                      AND NOT EXISTS (
                          SELECT 1 FROM triage_outbox earlier
                          WHERE earlier.patient_id=event.patient_id
                            AND earlier.version<event.version AND earlier.published_at IS NULL
                      )
                    ORDER BY event.created_at,event.event_id
                    FOR UPDATE OF event SKIP LOCKED
                    LIMIT :batchSize
                ), claimed AS (
                    UPDATE triage_outbox event
                    SET claim_token=:claimToken,lease_until=NOW()+interval '30 seconds',
                        attempts=event.attempts+1
                    FROM candidates
                    WHERE event.event_id=candidates.event_id
                    RETURNING event.event_id,event.patient_id,event.payload,event.created_at
                )
                SELECT event_id,patient_id,payload,created_at FROM claimed ORDER BY created_at,event_id
                """;
        return db.sql(sql).bind("claimToken", claimToken).bind("batchSize", batchSize)
                .map((row, metadata) -> new OutboxItem(row.get("event_id", UUID.class),
                        row.get("patient_id", UUID.class), row.get("payload", String.class)))
                .all().collectList();
    }

    Mono<Long> oldestPendingOutboxAgeSeconds() {
        return db.sql("""
                        SELECT COALESCE(EXTRACT(EPOCH FROM NOW()-MIN(created_at)),0)::bigint AS age_seconds
                        FROM triage_outbox WHERE published_at IS NULL
                        """)
                .map((row, metadata) -> row.get("age_seconds", Long.class))
                .one();
    }

    Mono<Long> markPublished(UUID eventId, UUID claimToken) {
        return db.sql("""
                        UPDATE triage_outbox
                        SET published_at=NOW(),claim_token=NULL,lease_until=NULL
                        WHERE event_id=:eventId AND claim_token=:claimToken AND published_at IS NULL
                        """)
                .bind("eventId", eventId).bind("claimToken", claimToken).fetch().rowsUpdated();
    }

    Mono<Long> markForRetry(UUID eventId, UUID claimToken) {
        return db.sql("""
                        UPDATE triage_outbox
                        SET next_attempt_at=NOW()
                              + LEAST(300,POWER(2,LEAST(attempts,8))) * interval '1 second'
                              + random() * interval '5 seconds',
                            claim_token=NULL,lease_until=NULL
                        WHERE event_id=:eventId AND claim_token=:claimToken AND published_at IS NULL
                        """)
                .bind("eventId", eventId).bind("claimToken", claimToken).fetch().rowsUpdated();
    }

    Mono<List<Map<String, Object>>> report(OffsetDateTime from, OffsetDateTime to) {
        String sql = """
                WITH cohort AS (
                    SELECT date_trunc('hour',registered_at,'UTC') AS hour,level,
                           extract(epoch FROM first_consult_at-registered_at)/60.0 AS wait_min
                    FROM triage_visit WHERE registered_at>=:from AND registered_at<:to
                )
                SELECT hour,count(*) AS total,
                       count(*) FILTER(WHERE level='CRITICO') AS critical,
                       count(*) FILTER(WHERE level='URGENTE') AS urgent,
                       count(*) FILTER(WHERE level='URGENTE_2') AS urgent_2,
                       count(*) FILTER(WHERE level='NO_URGENTE') AS non_urgent,
                       count(*) FILTER(WHERE level='NO_URGENTE_2') AS non_urgent_2,
                       round(avg(wait_min)::numeric,2) AS average_wait,
                       round((percentile_cont(0.95) WITHIN GROUP(ORDER BY wait_min))::numeric,2) AS p95_wait
                FROM cohort GROUP BY hour ORDER BY hour
                """;
        return db.sql(sql).bind("from", from).bind("to", to)
                .map((row, metadata) -> {
                    Map<String, Object> levels = new LinkedHashMap<>();
                    levels.put("CRITICO", row.get("critical", Long.class));
                    levels.put("URGENTE", row.get("urgent", Long.class));
                    levels.put("URGENTE_2", row.get("urgent_2", Long.class));
                    levels.put("NO_URGENTE", row.get("non_urgent", Long.class));
                    levels.put("NO_URGENTE_2", row.get("non_urgent_2", Long.class));
                    Map<String, Object> result = new LinkedHashMap<>();
                    result.put("hora", row.get("hour", OffsetDateTime.class));
                    result.put("total", row.get("total", Long.class));
                    result.put("porNivel", levels);
                    result.put("esperaPromedioMinutos", row.get("average_wait", Double.class));
                    result.put("p95Minutos", row.get("p95_wait", Double.class));
                    return result;
                }).all().collectList();
    }

    @Transactional
    Mono<Triage.Visit> transition(UUID id, Triage.State next) {
        return transition(id, next, UUID.randomUUID().toString());
    }

    @Transactional
    Mono<Triage.Visit> transition(UUID id, Triage.State next, String correlationId) {
        return get(id).flatMap(old -> {
            boolean allowed = old.estado() == Triage.State.REGISTRADO
                    && (next == Triage.State.EN_CONSULTA || next == Triage.State.ALTA)
                    || old.estado() == Triage.State.EN_CONSULTA && next == Triage.State.ALTA;
            if (!allowed) {
                return Mono.error(new IllegalStateException("Transición inválida: " + old.estado() + " -> " + next));
            }

            Instant now = Instant.now();
            long version = old.version() + 1;
            UUID eventId = UUID.randomUUID();
            Instant firstConsult = next == Triage.State.EN_CONSULTA ? now : old.primeraConsulta();
            Triage.Visit updated = new Triage.Visit(id, old.paciente(), old.nivel(), old.slaMinutos(), next,
                    old.fechaRegistro(), now, firstConsult, old.escalado(), version);
            String eventType = next == Triage.State.ALTA ? "paciente_alta" : "paciente_en_consulta";
            Triage.Event event = new Triage.Event(eventId, id, version, eventType, old.nivel(), next,
                    old.escalado(), now, correlationId);

            DatabaseClient.GenericExecuteSpec update = db.sql("""
                            UPDATE triage_visit
                            SET state=:state,state_at=:now,first_consult_at=:first,version=:version
                            WHERE id=:id AND version=:oldVersion
                            """)
                    .bind("state", next.name()).bind("now", now);
            update = firstConsult == null ? update.bindNull("first", Instant.class) : update.bind("first", firstConsult);
            return update.bind("version", version).bind("id", id).bind("oldVersion", old.version()).fetch().rowsUpdated()
                    .flatMap(rows -> rows == 1 ? Mono.just(updated)
                            : Mono.error(new IllegalStateException("Conflicto concurrente, reintente")))
                    .flatMap(visit -> insertAudit(eventId, id, now, old.estado(), next, eventType,
                                    old.escalado(), old.escalado(), version)
                            .then(writeOutbox(event, now))
                            .thenReturn(visit));
        });
    }

    private Mono<Long> insertAudit(UUID eventId, UUID patientId, Instant occurredAt,
                                   Triage.State previous, Triage.State next, String eventType,
                                   boolean previousEscalated, boolean nextEscalated, long version) {
        DatabaseClient.GenericExecuteSpec statement = db.sql("""
                        INSERT INTO triage_audit
                          (event_id,patient_id,occurred_at,previous_state,new_state,event_type,
                           previous_escalated,new_escalated,version)
                        VALUES (:eventId,:patientId,:occurredAt,:previous,:next,:eventType,
                                :previousEscalated,:nextEscalated,:version)
                        """)
                .bind("eventId", eventId).bind("patientId", patientId).bind("occurredAt", occurredAt);
        statement = previous == null ? statement.bindNull("previous", String.class)
                : statement.bind("previous", previous.name());
        return statement.bind("next", next.name()).bind("eventType", eventType)
                .bind("previousEscalated", previousEscalated).bind("nextEscalated", nextEscalated)
                .bind("version", version).fetch().rowsUpdated();
    }

    private Mono<Long> insertOutbox(UUID eventId, UUID patientId, long version, String payload, Instant createdAt) {
        return db.sql("""
                        INSERT INTO triage_outbox(event_id,patient_id,version,payload,created_at)
                        VALUES (:eventId,:patientId,:version,CAST(:payload AS jsonb),:createdAt)
                        """)
                .bind("eventId", eventId).bind("patientId", patientId).bind("version", version)
                .bind("payload", payload).bind("createdAt", createdAt).fetch().rowsUpdated();
    }

    private Mono<Long> writeOutbox(Triage.Event event, Instant createdAt) {
        try {
            return insertOutbox(event.eventId(), event.pacienteId(), event.version(),
                    json.writeValueAsString(event), createdAt);
        } catch (JsonProcessingException error) {
            return Mono.error(new IllegalStateException("Could not encode triage event", error));
        }
    }

    private static int slaFor(Triage.Level level) {
        return switch (level) {
            case CRITICO -> 5;
            case URGENTE -> 10;
            case URGENTE_2 -> 30;
            case NO_URGENTE -> 60;
            case NO_URGENTE_2 -> 120;
        };
    }

    private static Instant instant(io.r2dbc.spi.Row row, String column) {
        return Optional.ofNullable(row.get(column, OffsetDateTime.class)).map(OffsetDateTime::toInstant).orElse(null);
    }

    private static Instant optionalInstant(io.r2dbc.spi.Row row, String column) {
        return instant(row, column);
    }

    record OutboxItem(UUID eventId, UUID patientId, String payload) {
    }
}
