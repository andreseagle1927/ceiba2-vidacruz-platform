package com.vidacruz.assistant;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;import org.springframework.web.bind.annotation.*;import reactor.core.publisher.Mono;import java.util.*;
@RestController @RequestMapping("/asistente") public class AssistantController {
 private final ReactiveStringRedisTemplate redis; private final ProtocolRag rag;
 AssistantController(ReactiveStringRedisTemplate redis,ProtocolRag rag){this.redis=redis;this.rag=rag;}
 @PostMapping("/consulta") public Mono<Map<String,Object>> query(@RequestBody Map<String,String> body){String question=body.getOrDefault("pregunta","").trim();if(question.isBlank())return Mono.error(new IllegalArgumentException("pregunta es obligatoria"));return rag.answer(question);}
 @GetMapping("/estado-urgencias") public Mono<Map<String,Integer>> status(){List<String> levels=List.of("CRITICO","URGENTE","URGENTE_2","NO_URGENTE","NO_URGENTE_2");return reactor.core.publisher.Flux.fromIterable(levels).flatMap(l->redis.opsForValue().get("vidacruz:count:"+l).defaultIfEmpty("0").map(v->Map.entry(l,Integer.parseInt(v)))).collectMap(Map.Entry::getKey,Map.Entry::getValue);}
}
