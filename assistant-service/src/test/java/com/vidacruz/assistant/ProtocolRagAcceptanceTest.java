package com.vidacruz.assistant;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Flux;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ProtocolRagAcceptanceTest {
    private final AtomicInteger requests = new AtomicInteger();
    private final AtomicReference<String> selection = new AtomicReference<>("NONE");
    private final AtomicReference<RuntimeException> failure = new AtomicReference<>();
    private final ProtocolModel model = (instruction, context) -> {
        requests.incrementAndGet();
        if (failure.get() != null) {
            return Flux.error(failure.get());
        }
        return Flux.just(selection.get());
    };

    private ProtocolRag rag(String key) {
        return new ProtocolRag(new ProtocolRetriever(), model, new SimpleMeterRegistry(), key,
                Duration.ofSeconds(2), !key.isBlank());
    }

    @Test
    void protocolCorpusContainsAllSevenVerbatimSections() {
        var sections = new ProtocolRetriever().sections();
        assertEquals(7, sections.size());
        assertEquals("Presión arterial ≥ 180/120 mmHg. Si hay daño de órgano diana es emergencia; si no, urgencia.",
                sections.get(0).text());
        assertEquals("Nifedipino sublingual. Reducción intravenosa rápida sin monitorización en cuidados intensivos.",
                sections.get(2).text());
    }

    @Test
    void retrievalReturnsTheRequiredHypertensiveCrisisSection() {
        selection.set("PROTO-001-MEDIDAS");
        var answer = rag("configured").answer("¿Cuáles son las medidas iniciales ante una crisis hipertensiva?").block();
        assertEquals("Reconfirmar la presión tras 5 minutos de reposo. No reducir la presión más de un 25% en la primera hora. Vigilar signos de encefalopatía.",
                answer.get("respuesta"));
    }

    @Test
    void retrievalReturnsTheRequiredSepsisSection() {
        selection.set("PROTO-002-ACCIONES");
        var answer = rag("configured").answer("¿Cuándo se administra el primer antibiótico en sepsis?").block();
        assertEquals("PROTO-002", ((java.util.Map<?, ?>) ((List<?>) answer.get("fuentes")).getFirst()).get("protocolo"));
        assertEquals(1, requests.get());
    }

    @Test
    void retrievalReturnsTheRequiredPediatricClassificationSection() {
        selection.set("PROTO-003-CLASIFICACION");
        var answer = rag("configured").answer("¿Cómo se clasifica la deshidratación pediátrica?").block();
        assertEquals("Leve (pérdida 3-5% del peso), moderada (5-8%), severa (>8% o alteración del estado mental).",
                answer.get("respuesta"));
    }

    @Test
    void unrelatedQuestionsAbstainWithoutCallingTheModel() {
        for (String question : List.of("¿Cuál es el tratamiento de primera línea para diabetes tipo 2?",
                "¿Cómo se maneja una fractura de tobillo?")) {
            var answer = rag("configured").answer(question).block();
            assertEquals("No existe protocolo disponible", answer.get("respuesta"));
            assertEquals(List.of(), answer.get("fuentes"));
        }
        assertEquals(0, requests.get());
    }

    @Test
    void queryOnlyRetrievesEligibleSectionsAndNeverReturnsModelProse() {
        selection.set("PROTO-003-CLASIFICACION");
        var answer = rag("configured").answer("¿Cómo se clasifica la deshidratación pediátrica?").block();
        assertEquals("Leve (pérdida 3-5% del peso), moderada (5-8%), severa (>8% o alteración del estado mental).",
                answer.get("respuesta"));
    }

    @Test
    void rejectsUnknownOrOutOfCandidateSelections() {
        selection.set("PROTO-001-MEDIDAS,PROTO-999-INVENTADO");
        assertThrows(ResponseStatusException.class,
                () -> rag("configured").answer("¿Qué medidas para crisis hipertensiva?").block());
    }

    @Test
    void missingProviderCredentialReportsServiceUnavailable() {
        assertEquals(503, assertThrows(ResponseStatusException.class,
                () -> rag("").answer("¿Qué protocolo de sepsis aplica?").block()).getStatusCode().value());
        assertEquals(0, requests.get());
    }

    @Test
    void providerFailureReportsServiceUnavailable() {
        failure.set(new IllegalStateException("provider unavailable"));
        assertEquals(503, assertThrows(ResponseStatusException.class,
                () -> rag("configured").answer("¿Cuáles son criterios qSOFA?").block()).getStatusCode().value());
    }
}
