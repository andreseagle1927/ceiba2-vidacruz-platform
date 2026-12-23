package com.vidacruz.triage;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.publisher.SignalType;

import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

@Component
@ConditionalOnProperty(name = "outbox.enabled", havingValue = "true", matchIfMissing = true)
class OutboxPublisher {
    private static final Logger log = LoggerFactory.getLogger(OutboxPublisher.class);
    private static final String TOPIC = "triaje.eventos";
    private static final int BATCH_SIZE = 100;

    private final VisitRepository visits;
    private final KafkaTemplate<String, String> kafka;
    private final TriageMetrics metrics;
    private final AtomicBoolean running = new AtomicBoolean();

    OutboxPublisher(VisitRepository visits, KafkaTemplate<String, String> kafka, TriageMetrics metrics) {
        this.visits = visits;
        this.kafka = kafka;
        this.metrics = metrics;
    }

    @Scheduled(fixedDelayString = "${outbox.interval-ms:1000}")
    void publish() {
        if (!running.compareAndSet(false, true)) {
            return;
        }

        UUID claimToken = UUID.randomUUID();
        visits.oldestPendingOutboxAgeSeconds()
                .doOnNext(metrics::recordOldestOutboxAge)
                .then(visits.claimOutbox(claimToken, BATCH_SIZE))
                .flatMapMany(Flux::fromIterable)
                .concatMap(event -> send(event, claimToken))
                .then()
                .doFinally(this::completed)
                .subscribe(null, error -> log.warn("Outbox poll failed with {}", error.getClass().getSimpleName()));
    }

    private Mono<Void> send(VisitRepository.OutboxItem event, UUID claimToken) {
        return Mono.fromFuture(kafka.send(TOPIC, event.patientId().toString(), event.payload()))
                .flatMap(result -> visits.markPublished(event.eventId(), claimToken))
                .then()
                .onErrorResume(error -> visits.markForRetry(event.eventId(), claimToken)
                        .doOnError(markError -> log.error("Outbox retry could not be recorded: {}",
                                markError.getClass().getSimpleName()))
                        .then(Mono.empty()));
    }

    private void completed(SignalType ignored) {
        running.set(false);
    }
}
