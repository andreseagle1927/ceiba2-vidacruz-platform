package com.vidacruz.triage;
import org.springframework.web.bind.annotation.*;import org.springframework.http.*;import reactor.core.publisher.Mono;import java.util.*;
@RestController @RequestMapping("/triage") public class TriageController {
 private final VisitRepository visits; public TriageController(VisitRepository visits){this.visits=visits;}
 @PostMapping("/pacientes") public Mono<ResponseEntity<Triage.Visit>> register(@RequestBody Triage.Input input){return visits.register(input).map(v->ResponseEntity.status(201).body(v));}
 @GetMapping("/pacientes/{id}") public Mono<Triage.Visit> get(@PathVariable UUID id){return visits.get(id);}
 @PatchMapping("/pacientes/{id}/estado") public Mono<Triage.Visit> transition(@PathVariable UUID id,@RequestBody Map<String,String> body){try{return visits.transition(id,Triage.State.valueOf(body.get("estado")));}catch(RuntimeException e){return Mono.error(e);}}
 @GetMapping("/reportes/operacion") public Mono<List<Map<String,Object>>> report(@RequestParam java.time.OffsetDateTime desde,@RequestParam java.time.OffsetDateTime hasta){if(!desde.isBefore(hasta))return Mono.error(new IllegalArgumentException("desde debe ser anterior a hasta"));return visits.report(desde,hasta);}
 @ExceptionHandler(IllegalArgumentException.class) ResponseEntity<Map<String,String>> bad(RuntimeException e){return ResponseEntity.badRequest().body(Map.of("mensaje",e.getMessage()));}
 @ExceptionHandler(IllegalStateException.class) ResponseEntity<Map<String,String>> conflict(RuntimeException e){return ResponseEntity.status(409).body(Map.of("mensaje",e.getMessage()));}
 @ExceptionHandler(NoSuchElementException.class) ResponseEntity<Map<String,String>> missing(RuntimeException e){return ResponseEntity.notFound().build();}
}
