package com.vidacruz.triage;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import reactor.core.publisher.SignalType;

import java.util.concurrent.atomic.AtomicBoolean;

@Component
class EscalationScheduler {
    private static final Logger log = LoggerFactory.getLogger(EscalationScheduler.class);
    private final VisitRepository visits;
    private final AtomicBoolean running = new AtomicBoolean();

    EscalationScheduler(VisitRepository visits) {
        this.visits = visits;
    }

    @Scheduled(fixedDelayString = "${triage.scan-interval:10000}")
    void tick() {
        if (!running.compareAndSet(false, true)) {
            return;
        }
        visits.escalateDue()
                .doFinally(this::completed)
                .subscribe(count -> {
                }, error -> log.warn("SLA escalation scan failed with {}", error.getClass().getSimpleName()));
    }

    private void completed(SignalType ignored) {
        running.set(false);
    }
}
