package com.vidacruz.triage;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.UUID;

@RestController
@RequestMapping("/triage")
public class TriageController {
    private final VisitRepository visits;

    public TriageController(VisitRepository visits) {
        this.visits = visits;
    }

    @PostMapping("/pacientes")
    public Mono<ResponseEntity<Triage.Visit>> register(@RequestBody Triage.Input input,
                                                        @RequestHeader("X-Correlation-ID") String correlationId) {
        return visits.register(input, correlationId)
                .map(visit -> ResponseEntity.status(HttpStatus.CREATED).body(visit));
    }

    @GetMapping("/pacientes/{id}")
    public Mono<Triage.Visit> get(@PathVariable UUID id) {
        return visits.get(id);
    }

    @PatchMapping("/pacientes/{id}/estado")
    public Mono<Triage.Visit> transition(@PathVariable UUID id,
                                         @RequestBody Map<String, String> body,
                                         @RequestHeader("X-Correlation-ID") String correlationId) {
        String requested = body.get("estado");
        if (requested == null) {
            return Mono.error(new IllegalArgumentException("estado es obligatorio"));
        }
        final Triage.State next;
        try {
            next = Triage.State.valueOf(requested);
        } catch (IllegalArgumentException error) {
            return Mono.error(new IllegalArgumentException("estado desconocido: " + requested, error));
        }
        return visits.transition(id, next, correlationId);
    }

    @GetMapping("/reportes/operacion")
    public Mono<List<Map<String, Object>>> report(@RequestParam OffsetDateTime desde,
                                                   @RequestParam OffsetDateTime hasta) {
        if (!desde.isBefore(hasta)) {
            return Mono.error(new IllegalArgumentException("desde debe ser anterior a hasta"));
        }
        return visits.report(desde, hasta);
    }

    @ExceptionHandler(IllegalArgumentException.class)
    ResponseEntity<Map<String, String>> badRequest(IllegalArgumentException error, ServerWebExchange exchange) {
        return ResponseEntity.badRequest().body(Map.of(
                "codigo", "CAMPO_INVALIDO",
                "mensaje", safeMessage(error),
                "correlationId", exchange.getResponse().getHeaders().getFirst("X-Correlation-ID")));
    }

    @ExceptionHandler(IllegalStateException.class)
    ResponseEntity<Map<String, String>> conflict(IllegalStateException error, ServerWebExchange exchange) {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of(
                "codigo", "TRANSICION_INVALIDA",
                "mensaje", safeMessage(error),
                "correlationId", exchange.getResponse().getHeaders().getFirst("X-Correlation-ID")));
    }

    @ExceptionHandler(NoSuchElementException.class)
    ResponseEntity<Map<String, String>> missing(NoSuchElementException error, ServerWebExchange exchange) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of(
                "codigo", "PACIENTE_NO_ENCONTRADO",
                "mensaje", "Paciente no encontrado",
                "correlationId", exchange.getResponse().getHeaders().getFirst("X-Correlation-ID")));
    }

    private String safeMessage(RuntimeException error) {
        return error.getMessage() == null ? "Solicitud inválida" : error.getMessage();
    }
}
