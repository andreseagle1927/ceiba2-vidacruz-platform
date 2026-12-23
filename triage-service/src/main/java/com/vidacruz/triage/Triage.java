package com.vidacruz.triage;

import java.time.*;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

public final class Triage {
  private Triage() {}
  public enum Level { CRITICO, URGENTE, URGENTE_2, NO_URGENTE, NO_URGENTE_2 }
  public enum State { REGISTRADO, EN_CONSULTA, ALTA }
  public record Input(String nombreCompleto, int edad, int frecuenciaCardiaca, int presionSistolica, int presionDiastolica, int spo2, double temperatura, int dolor, int gcs, String quejaPrincipal) {}
  public record Visit(UUID id, Input paciente, Level nivel, int slaMinutos, State estado, Instant fechaRegistro, Instant fechaEstado, Instant primeraConsulta, boolean escalado, long version) {}
  public record Event(UUID eventId, UUID pacienteId, long version, String tipo, Level nivel, State estado, boolean escalado, Instant ocurridoEn) {}
  public static Level classify(Input p) {
    if (p.frecuenciaCardiaca()<40 || p.frecuenciaCardiaca()>120 || p.spo2()<90 || p.presionSistolica()<90 || p.gcs()<=8) return Level.CRITICO;
    if (p.spo2()<=93 || p.presionSistolica()<=100 || p.temperatura()>=38.5 || p.gcs()<=13) return Level.URGENTE;
    if (p.frecuenciaCardiaca()>=90 || p.temperatura()>=38 || p.dolor()>=7) return Level.URGENTE_2;
    String complaint=p.quejaPrincipal().trim().toLowerCase(Locale.ROOT).replaceAll("\\s+"," ");
    if (Set.of("documentos","recolección de resultados","renovación de recetario","vacunación","seguimiento").contains(complaint)) return Level.NO_URGENTE_2;
    return Level.NO_URGENTE;
  }
  public static void validate(Input p) {
    if(p.nombreCompleto()==null || p.nombreCompleto().trim().codePointCount(0,p.nombreCompleto().trim().length())<3 || p.nombreCompleto().trim().length()>100) throw new IllegalArgumentException("nombreCompleto debe tener de 3 a 100 caracteres");
    range("edad",p.edad(),0,120); range("frecuenciaCardiaca",p.frecuenciaCardiaca(),20,250); range("presionSistolica",p.presionSistolica(),60,260); range("presionDiastolica",p.presionDiastolica(),30,160);
    if(p.presionDiastolica()>=p.presionSistolica()) throw new IllegalArgumentException("presionDiastolica debe ser menor que presionSistolica");
    range("spo2",p.spo2(),70,100); if(p.temperatura()<34 || p.temperatura()>42) throw new IllegalArgumentException("temperatura fuera de rango 34-42"); range("dolor",p.dolor(),0,10); range("gcs",p.gcs(),3,15);
    if(p.quejaPrincipal()==null || p.quejaPrincipal().isBlank()) throw new IllegalArgumentException("quejaPrincipal es obligatoria");
  }
  private static void range(String f,int v,int lo,int hi){if(v<lo||v>hi)throw new IllegalArgumentException(f+" fuera de rango "+lo+"-"+hi);}
  public static final class Store {
    private final Map<UUID,Visit> visits=new ConcurrentHashMap<>(); private final List<Event> events=Collections.synchronizedList(new ArrayList<>()); private final AtomicLong versions=new AtomicLong(); private final Clock clock;
    public Store(Clock clock){this.clock=clock;}
    public Visit register(Input p){validate(p); Instant now=clock.instant(); Visit v=new Visit(UUID.randomUUID(),p,classify(p),switch(classify(p)){case CRITICO->5;case URGENTE->10;case URGENTE_2->30;case NO_URGENTE->60;case NO_URGENTE_2->120;},State.REGISTRADO,now,now,null,false,versions.incrementAndGet()); visits.put(v.id(),v); publish(v,"paciente_registrado");return v;}
    public Visit get(UUID id){Visit v=visits.get(id);if(v==null)throw new NoSuchElementException("Paciente no encontrado");return v;}
    public Visit transition(UUID id,State next){Visit old=get(id); boolean valid=(old.estado()==State.REGISTRADO&&(next==State.EN_CONSULTA||next==State.ALTA))||(old.estado()==State.EN_CONSULTA&&next==State.ALTA); if(!valid)throw new IllegalStateException("Transición inválida: "+old.estado()+" -> "+next); Instant now=clock.instant(); Visit v=new Visit(id,old.paciente(),old.nivel(),old.slaMinutos(),next,old.fechaRegistro(),now,next==State.EN_CONSULTA?now:old.primeraConsulta(),old.escalado(),versions.incrementAndGet()); visits.put(id,v);publish(v,next==State.ALTA?"paciente_alta":"paciente_en_consulta");return v;}
    public synchronized int escalateDue(){int n=0;Instant now=clock.instant();for(Visit old:List.copyOf(visits.values())) if(old.estado()==State.REGISTRADO && !old.escalado() && now.isAfter(old.fechaRegistro().plusSeconds(old.slaMinutos()*60L))){Visit v=new Visit(old.id(),old.paciente(),old.nivel(),old.slaMinutos(),old.estado(),old.fechaRegistro(),old.fechaEstado(),old.primeraConsulta(),true,versions.incrementAndGet()); visits.put(v.id(),v);publish(v,"paciente_escalado");n++;} return n;}
    private void publish(Visit v,String type){events.add(new Event(UUID.randomUUID(),v.id(),v.version(),type,v.nivel(),v.estado(),v.escalado(),clock.instant()));}
    public List<Event> events(){return List.copyOf(events);} public Collection<Visit> all(){return List.copyOf(visits.values());}
  }
}
