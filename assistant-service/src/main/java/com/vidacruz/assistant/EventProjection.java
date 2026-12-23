package com.vidacruz.assistant;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Set;

@Component
final class EventProjection {
    private static final Set<String> LEVELS = Set.of("CRITICO", "URGENTE", "URGENTE_2", "NO_URGENTE", "NO_URGENTE_2");
    private static final Set<String> STATES = Set.of("REGISTRADO", "EN_CONSULTA", "ALTA");
    private static final String PATIENTS_KEY = "vidacruz:patients";
    private static final String UPDATE_COUNTS = """
            local old=redis.call('HGET',KEYS[1],ARGV[1])
            local version=tonumber(ARGV[2])
            if old then
              local previous={}
              for item in string.gmatch(old,'[^|]+') do table.insert(previous,item) end
              if tonumber(previous[3]) >= version then return 0 end
              if previous[2] ~= 'ALTA' then redis.call('DECR','vidacruz:count:'..previous[1]) end
            end
            if ARGV[4] ~= 'ALTA' then redis.call('INCR','vidacruz:count:'..ARGV[3]) end
            redis.call('HSET',KEYS[1],ARGV[1],ARGV[3]..'|'..ARGV[4]..'|'..ARGV[2])
            return 1
            """;

    private final ObjectMapper json;
    private final StringRedisTemplate redis;
    private final DefaultRedisScript<Long> updateCounts = new DefaultRedisScript<>(UPDATE_COUNTS, Long.class);

    EventProjection(ObjectMapper json, StringRedisTemplate redis) {
        this.json = json;
        this.redis = redis;
    }

    @KafkaListener(topics = "triaje.eventos", groupId = "${assistant.kafka.group-id:assistant-projection}")
    void onEvent(String payload) {
        try {
            JsonNode event = json.readTree(payload);
            String patientId = requiredText(event, "pacienteId");
            String level = requiredText(event, "nivel");
            String state = requiredText(event, "estado");
            long version = event.path("version").asLong(-1);
            if (!LEVELS.contains(level) || !STATES.contains(state) || version < 1) {
                throw new IllegalArgumentException("Event level, state or version is invalid");
            }
            redis.execute(updateCounts, List.of(PATIENTS_KEY), patientId, Long.toString(version), level, state);
        } catch (Exception error) {
            throw new IllegalArgumentException("Evento de triaje inválido", error);
        }
    }

    private String requiredText(JsonNode event, String field) {
        JsonNode value = event.get(field);
        if (value == null || !value.isTextual() || value.asText().isBlank()) {
            throw new IllegalArgumentException("Missing event field: " + field);
        }
        return value.asText();
    }
}
