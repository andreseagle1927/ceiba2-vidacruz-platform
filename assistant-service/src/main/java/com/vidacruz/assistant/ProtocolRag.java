package com.vidacruz.assistant;

import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.reactor.circuitbreaker.operator.CircuitBreakerOperator;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

@Service
final class ProtocolRag {
    private static final String NO_PROTOCOL = "No existe protocolo disponible";
    private static final Pattern SELECTION = Pattern.compile("PROTO-\\d{3}-[A-Z]+(?:,PROTO-\\d{3}-[A-Z]+)*");
    private static final String SELECTION_INSTRUCTION = "Elige únicamente claves de secciones que contengan explícitamente la respuesta. "
            + "Devuelve solo claves separadas por comas, o NONE si ninguna sección basta. No agregues explicaciones.";

    private final ProtocolRetriever retriever;
    private final ProtocolModel model;
    private final String apiKey;
    private final boolean llmEnabled;
    private final Duration timeout;
    private final CircuitBreaker breaker;
    private final MeterRegistry metrics;

    ProtocolRag(ProtocolRetriever retriever,
                ProtocolModel model,
                MeterRegistry metrics,
                @Value("${LLM_API_KEY:}") String apiKey,
                @Value("${assistant.llm.timeout:30s}") Duration timeout,
                @Value("${assistant.llm.enabled:true}") boolean llmEnabled) {
        this.retriever = retriever;
        this.model = model;
        this.metrics = metrics;
        this.apiKey = apiKey;
        this.llmEnabled = llmEnabled;
        this.timeout = timeout;
        this.breaker = CircuitBreaker.ofDefaults("protocol-llm");
        metrics.gauge("assistant.llm.breaker.state", breaker,
                value -> value.getState().getOrder());
    }

    Mono<Map<String, Object>> answer(String question) {
        List<ProtocolSection> candidates = retriever.retrieve(question, 3);
        if (candidates.isEmpty()) {
            metrics.counter("assistant.rag.requests", "outcome", "abstained").increment();
            return Mono.just(abstention());
        }
        if (!llmEnabled || apiKey.isBlank()) {
            return Mono.error(unavailable("LLM_API_KEY no configurada", null));
        }

        String prompt = candidates.stream()
                .map(section -> section.key() + " | " + section.protocolId() + " | " + section.title() + " | " + section.text())
                .reduce((left, right) -> left + "\n" + right)
                .orElseThrow();

        Timer.Sample sample = Timer.start(metrics);
        return model.select(SELECTION_INSTRUCTION, "Secciones recuperadas:\n" + prompt + "\nPregunta: " + question)
                .timeout(timeout)
                .collectList()
                .map(parts -> mapSelection(String.join("", parts), candidates))
                .transformDeferred(CircuitBreakerOperator.of(breaker))
                .doOnSuccess(ignored -> {
                    sample.stop(metrics.timer("assistant.llm.requests", "outcome", "success"));
                    metrics.counter("assistant.rag.requests", "outcome", "answered").increment();
                })
                .doOnError(error -> sample.stop(metrics.timer("assistant.llm.requests", "outcome", outcome(error))))
                .onErrorMap(this::mapFailure);
    }

    private Map<String, Object> mapSelection(String raw, List<ProtocolSection> candidates) {
        String selection = raw.trim().toUpperCase(Locale.ROOT).replaceAll("\\s+", "");
        if (selection.equals("NONE")) {
            return abstention();
        }
        if (!SELECTION.matcher(selection).matches()) {
            throw new IllegalStateException("RESPUESTA_NO_VERIFICABLE");
        }

        List<String> keys = Arrays.asList(selection.split(","));
        if (new HashSet<>(keys).size() != keys.size()) {
            throw new IllegalStateException("RESPUESTA_NO_VERIFICABLE");
        }
        Map<String, ProtocolSection> eligible = new LinkedHashMap<>();
        candidates.forEach(section -> eligible.put(section.key(), section));
        List<ProtocolSection> selected = new ArrayList<>(keys.size());
        for (String key : keys) {
            ProtocolSection section = eligible.get(key);
            if (section == null) {
                throw new IllegalStateException("RESPUESTA_NO_VERIFICABLE");
            }
            selected.add(section);
        }

        List<Map<String, String>> sources = selected.stream()
                .map(section -> Map.of("protocolo", section.protocolId(), "seccion", section.title()))
                .toList();
        String answer = String.join(" ", selected.stream().map(ProtocolSection::text).toList());
        return Map.of("respuesta", answer, "fuentes", sources);
    }

    private Throwable mapFailure(Throwable error) {
        if (error instanceof ResponseStatusException) {
            return error;
        }
        if (error instanceof IllegalStateException && "RESPUESTA_NO_VERIFICABLE".equals(error.getMessage())) {
            metrics.counter("assistant.rag.requests", "outcome", "invalid_model_output").increment();
            return new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "RESPUESTA_NO_VERIFICABLE", error);
        }
        return unavailable("Proveedor de IA no disponible", error);
    }

    private ResponseStatusException unavailable(String message, Throwable cause) {
        metrics.counter("assistant.rag.requests", "outcome", "provider_unavailable").increment();
        return new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                "ASISTENTE_NO_DISPONIBLE: " + message, cause);
    }

    private String outcome(Throwable error) {
        return error instanceof IllegalStateException ? "invalid_model_output" : "failure";
    }

    private Map<String, Object> abstention() {
        return Map.of("respuesta", NO_PROTOCOL, "fuentes", List.of());
    }
}
