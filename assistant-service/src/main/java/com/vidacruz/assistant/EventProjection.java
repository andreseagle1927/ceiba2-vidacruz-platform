package com.vidacruz.assistant;
import com.fasterxml.jackson.databind.*;import org.springframework.data.redis.core.StringRedisTemplate;import org.springframework.data.redis.core.script.DefaultRedisScript;import org.springframework.kafka.annotation.KafkaListener;import org.springframework.stereotype.Component;import java.util.*;
@Component class EventProjection {
 private final ObjectMapper json;private final StringRedisTemplate redis;
 private static final String SCRIPT="local old=redis.call('HGET',KEYS[1],ARGV[1]); local ver=tonumber(ARGV[2]); if old then local p={} for x in string.gmatch(old,'[^|]+') do table.insert(p,x) end; if tonumber(p[3])>=ver then return 0 end; if p[2]~='ALTA' then redis.call('DECR','vidacruz:count:'..p[1]) end end; if ARGV[4]~='ALTA' then redis.call('INCR','vidacruz:count:'..ARGV[3]) end; redis.call('HSET',KEYS[1],ARGV[1],ARGV[3]..'|'..ARGV[4]..'|'..ARGV[2]); return 1";
 EventProjection(ObjectMapper json,StringRedisTemplate redis){this.json=json;this.redis=redis;}
 @KafkaListener(topics="triaje.eventos",groupId="${assistant.kafka.group-id:assistant-projection}") void onEvent(String payload){try{JsonNode e=json.readTree(payload);String patient=e.path("pacienteId").asText(),level=e.path("nivel").asText(),state=e.path("estado").asText();long version=e.path("version").asLong();DefaultRedisScript<Long> script=new DefaultRedisScript<>(SCRIPT,Long.class);redis.execute(script,List.of("vidacruz:patients"),patient,Long.toString(version),level,state);}catch(Exception ex){throw new IllegalArgumentException("Evento de triaje inválido",ex);}}
}
