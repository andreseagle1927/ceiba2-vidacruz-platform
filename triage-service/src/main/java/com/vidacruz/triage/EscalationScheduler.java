package com.vidacruz.triage;
import org.springframework.scheduling.annotation.*;import org.springframework.stereotype.Component;
@Component class EscalationScheduler {
 private final VisitRepository visits;
 EscalationScheduler(VisitRepository visits){this.visits=visits;}
 @Scheduled(fixedDelayString="${triage.scan-interval:10000}") void tick(){visits.escalateDue().subscribe();}
}
