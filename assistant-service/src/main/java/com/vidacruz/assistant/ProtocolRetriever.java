package com.vidacruz.assistant;

import org.springframework.stereotype.Component;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/** Small-corpus lexical retriever. All seven assignment sections are indexed at startup. */
@Component
final class ProtocolRetriever {
    private static final Pattern TOKEN = Pattern.compile("[\\p{L}\\p{N}]+", Pattern.UNICODE_CHARACTER_CLASS);
    private static final Set<String> STOP_WORDS = Set.of(
            "a", "al", "ante", "como", "con", "cual", "cuando", "de", "del", "el", "en", "es", "la",
            "las", "los", "para", "por", "primera", "que", "se", "si", "sin", "su", "tipo", "un", "una", "y");
    private static final List<ProtocolSection> CORPUS = List.of(
            new ProtocolSection("PROTO-001-DEFINICION", "PROTO-001", "Crisis Hipertensiva, manejo inicial", "Definición",
                    "Presión arterial ≥ 180/120 mmHg. Si hay daño de órgano diana es emergencia; si no, urgencia."),
            new ProtocolSection("PROTO-001-MEDIDAS", "PROTO-001", "Crisis Hipertensiva, manejo inicial", "Medidas iniciales",
                    "Reconfirmar la presión tras 5 minutos de reposo. No reducir la presión más de un 25% en la primera hora. Vigilar signos de encefalopatía."),
            new ProtocolSection("PROTO-001-CONTRAINDICACIONES", "PROTO-001", "Crisis Hipertensiva, manejo inicial", "Contraindicaciones",
                    "Nifedipino sublingual. Reducción intravenosa rápida sin monitorización en cuidados intensivos."),
            new ProtocolSection("PROTO-002-CRITERIOS", "PROTO-002", "Sepsis, identificación temprana (qSOFA)", "Criterios",
                    "2 o más de: frecuencia respiratoria ≥ 22, alteración del estado mental, presión sistólica ≤ 100 mmHg."),
            new ProtocolSection("PROTO-002-ACCIONES", "PROTO-002", "Sepsis, identificación temprana (qSOFA)", "Acciones iniciales",
                    "Lactato y hemocultivos antes del antibiótico. Antibiótico de amplio espectro en la primera hora. Fluidoterapia con 30 ml/kg de cristaloides si hay hipotensión o lactato ≥ 4."),
            new ProtocolSection("PROTO-003-CLASIFICACION", "PROTO-003", "Deshidratación pediátrica", "Clasificación",
                    "Leve (pérdida 3-5% del peso), moderada (5-8%), severa (>8% o alteración del estado mental)."),
            new ProtocolSection("PROTO-003-REHIDRATACION", "PROTO-003", "Deshidratación pediátrica", "Rehidratación",
                    "Leve o moderada sin vómito → solución oral 50 ml/kg en 4 horas. Severa → vía intravenosa, bolo de 20 ml/kg."));

    List<ProtocolSection> retrieve(String question, int limit) {
        Set<String> query = tokens(question);
        if (query.isEmpty()) {
            return List.of();
        }
        List<ScoredSection> matches = new ArrayList<>();
        for (ProtocolSection section : CORPUS) {
            Set<String> terms = tokens(section.protocolId() + " " + section.protocolTitle()
                    + " " + section.title() + " " + section.text());
            long overlap = query.stream().filter(terms::contains).count();
            if (overlap > 0) {
                matches.add(new ScoredSection(section, overlap, overlap / (double) query.size()));
            }
        }
        return matches.stream()
                .sorted(Comparator.comparingDouble(ScoredSection::score).reversed()
                        .thenComparing(Comparator.comparingLong(ScoredSection::overlap).reversed())
                        .thenComparing(item -> item.section().key()))
                .limit(limit)
                .map(ScoredSection::section)
                .toList();
    }

    List<ProtocolSection> sections() {
        return CORPUS;
    }

    private static Set<String> tokens(String value) {
        String normalized = Normalizer.normalize(value, Normalizer.Form.NFD)
                .replaceAll("\\p{M}+", "").toLowerCase(Locale.ROOT);
        var matcher = TOKEN.matcher(normalized);
        Set<String> result = new HashSet<>();
        while (matcher.find()) {
            String token = matcher.group();
            boolean shortNumber = token.matches("\\d+") && token.length() < 3;
            if (!shortNumber && !STOP_WORDS.contains(token) && token.length() > 1) {
                result.add(token);
            }
        }
        return result;
    }

    private record ScoredSection(ProtocolSection section, long overlap, double score) {
    }
}
