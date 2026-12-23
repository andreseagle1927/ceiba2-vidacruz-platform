package com.vidacruz.triage;

import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Component;

import java.util.concurrent.atomic.AtomicLong;

@Component
final class TriageMetrics {
    private final MeterRegistry registry;
    private final AtomicLong oldestOutboxAgeSeconds = new AtomicLong();

    TriageMetrics(MeterRegistry registry) {
        this.registry = registry;
        registry.gauge("triage.outbox.oldest.pending.seconds", oldestOutboxAgeSeconds);
    }

    void classificationCommitted(Triage.Level level) {
        registry.counter("triage.classifications.committed", "level", level.name()).increment();
    }

    void escalationsCommitted(Triage.Level level, long count) {
        if (count > 0) {
            registry.counter("triage.escalations.committed", "level", level.name()).increment(count);
        }
    }

    void recordOldestOutboxAge(long seconds) {
        oldestOutboxAgeSeconds.set(Math.max(0, seconds));
    }
}
