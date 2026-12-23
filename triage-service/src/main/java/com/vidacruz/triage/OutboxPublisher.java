package com.vidacruz.triage;
import org.springframework.kafka.core.KafkaTemplate;import org.springframework.r2dbc.core.DatabaseClient;import org.springframework.scheduling.annotation.*;import org.springframework.stereotype.Component;import reactor.core.publisher.Flux;import java.util.*;
@Component class OutboxPublisher {
 private final DatabaseClient db;private final KafkaTemplate<String,String> kafka;
 OutboxPublisher(DatabaseClient db,KafkaTemplate<String,String> kafka){this.db=db;this.kafka=kafka;}
 @Scheduled(fixedDelayString="${outbox.interval-ms:1000}") void publish(){db.sql("SELECT event_id,patient_id,payload FROM triage_outbox WHERE published_at IS NULL ORDER BY created_at LIMIT 100").map((r,m)->new Row(r.get("event_id",UUID.class),r.get("patient_id",UUID.class),r.get("payload",String.class))).all().concatMap(row->reactor.core.publisher.Mono.fromFuture(kafka.send("triaje.eventos",row.patient.toString(),row.payload)).then(db.sql("UPDATE triage_outbox SET published_at=NOW(),attempts=attempts+1 WHERE event_id=:id AND published_at IS NULL").bind("id",row.id).fetch().rowsUpdated())).subscribe();}
 private record Row(UUID id,UUID patient,String payload){}
}
