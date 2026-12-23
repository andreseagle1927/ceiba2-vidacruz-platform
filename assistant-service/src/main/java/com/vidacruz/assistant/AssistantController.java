package com.vidacruz.assistant;

import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/asistente")
public class AssistantController {
    private static final List<String> LEVELS = List.of(
            "CRITICO", "URGENTE", "URGENTE_2", "NO_URGENTE", "NO_URGENTE_2");

    private final ReactiveStringRedisTemplate redis;
    private final ProtocolRag rag;

    AssistantController(ReactiveStringRedisTemplate redis, ProtocolRag rag) {
        this.redis = redis;
        this.rag = rag;
    }

    @PostMapping("/consulta")
    public Mono<Map<String, Object>> query(@RequestBody Map<String, String> body) {
        String question = body.get("pregunta");
        if (question == null || question.isBlank()) {
            return Mono.error(new IllegalArgumentException("pregunta es obligatoria"));
        }
        return rag.answer(question.trim());
    }

    @GetMapping("/estado-urgencias")
    public Mono<Map<String, Integer>> status() {
        return Flux.fromIterable(LEVELS)
                .flatMap(level -> redis.opsForValue().get("vidacruz:count:" + level)
                        .defaultIfEmpty("0")
                        .map(value -> Map.entry(level, Integer.parseInt(value))))
                .collectMap(Map.Entry::getKey, Map.Entry::getValue)
                .onErrorMap(error -> new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                        "PROYECCION_NO_DISPONIBLE", error));
    }

    @ExceptionHandler(IllegalArgumentException.class)
    ResponseEntity<Map<String, String>> badRequest(IllegalArgumentException error, ServerWebExchange exchange) {
        return ResponseEntity.badRequest().body(Map.of(
                "codigo", "CAMPO_INVALIDO",
                "mensaje", error.getMessage() == null ? "Solicitud inválida" : error.getMessage(),
                "correlationId", exchange.getResponse().getHeaders().getFirst("X-Correlation-ID")));
    }
}
