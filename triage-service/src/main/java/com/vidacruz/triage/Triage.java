package com.vidacruz.triage;

import java.text.Normalizer;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/** Domain decisions and immutable values for emergency visit triage. */
public final class Triage {
    private static final Set<String> ADMINISTRATIVE_COMPLAINTS = Set.of(
            "documentos",
            "recolección de resultados",
            "renovación de recetario",
            "vacunación",
            "seguimiento");

    private Triage() {
    }

    public enum Level {
        CRITICO,
        URGENTE,
        URGENTE_2,
        NO_URGENTE,
        NO_URGENTE_2
    }

    public enum State {
        REGISTRADO,
        EN_CONSULTA,
        ALTA
    }

    public record Input(
            String nombreCompleto,
            Integer edad,
            Integer frecuenciaCardiaca,
            Integer presionSistolica,
            Integer presionDiastolica,
            Integer spo2,
            Double temperatura,
            Integer dolor,
            Integer gcs,
            String quejaPrincipal) {
    }

    public record Visit(
            UUID id,
            Input paciente,
            Level nivel,
            int slaMinutos,
            State estado,
            Instant fechaRegistro,
            Instant fechaEstado,
            Instant primeraConsulta,
            boolean escalado,
            long version) {
        public long getTiempoEnEstadoSegundos() {
            return Math.max(0, Duration.between(fechaEstado, Instant.now()).getSeconds());
        }
    }

    public record Event(
            UUID eventId,
            UUID pacienteId,
            long version,
            String tipo,
            Level nivel,
            State estado,
            boolean escalado,
            Instant ocurridoEn,
            String correlationId) {
    }

    /** Applies RN-01 severity precedence to a previously validated registration. */
    public static Level classify(Input patient) {
        if (patient.frecuenciaCardiaca() < 40
                || patient.frecuenciaCardiaca() > 120
                || patient.spo2() < 90
                || patient.presionSistolica() < 90
                || patient.gcs() <= 8) {
            return Level.CRITICO;
        }
        if (patient.spo2() <= 93
                || patient.presionSistolica() <= 100
                || patient.temperatura() >= 38.5
                || patient.gcs() <= 13) {
            return Level.URGENTE;
        }
        if (patient.frecuenciaCardiaca() >= 90
                || patient.temperatura() >= 38
                || patient.dolor() >= 7) {
            return Level.URGENTE_2;
        }

        String normalizedComplaint = Normalizer.normalize(
                        patient.quejaPrincipal().trim(), Normalizer.Form.NFC)
                .toLowerCase(Locale.ROOT)
                .replaceAll("\\s+", " ");
        return ADMINISTRATIVE_COMPLAINTS.contains(normalizedComplaint)
                ? Level.NO_URGENTE_2
                : Level.NO_URGENTE;
    }

    /** Validates all fields required by RF-01 before classification or persistence. */
    public static void validate(Input patient) {
        if (patient == null) {
            throw new IllegalArgumentException("paciente es obligatorio");
        }
        validateName(patient.nombreCompleto());
        required("edad", patient.edad());
        required("frecuenciaCardiaca", patient.frecuenciaCardiaca());
        required("presionSistolica", patient.presionSistolica());
        required("presionDiastolica", patient.presionDiastolica());
        required("spo2", patient.spo2());
        required("temperatura", patient.temperatura());
        required("dolor", patient.dolor());
        required("gcs", patient.gcs());

        range("edad", patient.edad(), 0, 120);
        range("frecuenciaCardiaca", patient.frecuenciaCardiaca(), 20, 250);
        range("presionSistolica", patient.presionSistolica(), 60, 260);
        range("presionDiastolica", patient.presionDiastolica(), 30, 160);
        if (patient.presionDiastolica() >= patient.presionSistolica()) {
            throw new IllegalArgumentException("presionDiastolica debe ser menor que presionSistolica");
        }
        range("spo2", patient.spo2(), 70, 100);
        validateTemperature(patient.temperatura());
        range("dolor", patient.dolor(), 0, 10);
        range("gcs", patient.gcs(), 3, 15);
        if (patient.quejaPrincipal() == null || patient.quejaPrincipal().isBlank()) {
            throw new IllegalArgumentException("quejaPrincipal es obligatoria");
        }
    }

    private static void validateName(String name) {
        if (name == null) {
            throw new IllegalArgumentException("nombreCompleto debe tener de 3 a 100 caracteres");
        }
        String trimmed = name.trim();
        int codePointCount = trimmed.codePointCount(0, trimmed.length());
        if (codePointCount < 3 || codePointCount > 100) {
            throw new IllegalArgumentException("nombreCompleto debe tener de 3 a 100 caracteres");
        }
    }

    private static void validateTemperature(Double temperature) {
        if (!Double.isFinite(temperature) || temperature < 34 || temperature > 42) {
            throw new IllegalArgumentException("temperatura fuera de rango 34-42");
        }
    }

    private static void required(String field, Object value) {
        if (value == null) {
            throw new IllegalArgumentException(field + " es obligatorio");
        }
    }

    private static void range(String field, Integer value, int minimum, int maximum) {
        if (value < minimum || value > maximum) {
            throw new IllegalArgumentException(
                    field + " fuera de rango " + minimum + "-" + maximum);
        }
    }

    /** In-memory reference model used by domain unit tests. */
    public static final class Store {
        private final Map<UUID, Visit> visits = new ConcurrentHashMap<>();
        private final List<Event> events = Collections.synchronizedList(new ArrayList<>());
        private final AtomicLong versions = new AtomicLong();
        private final Clock clock;

        public Store(Clock clock) {
            this.clock = clock;
        }

        public Visit register(Input patient) {
            validate(patient);
            Instant now = clock.instant();
            Level level = classify(patient);
            Visit visit = new Visit(
                    UUID.randomUUID(),
                    patient,
                    level,
                    slaMinutes(level),
                    State.REGISTRADO,
                    now,
                    now,
                    null,
                    false,
                    versions.incrementAndGet());
            visits.put(visit.id(), visit);
            publish(visit, "paciente_registrado");
            return visit;
        }

        public Visit get(UUID id) {
            Visit visit = visits.get(id);
            if (visit == null) {
                throw new NoSuchElementException("Paciente no encontrado");
            }
            return visit;
        }

        public Visit transition(UUID id, State next) {
            Visit current = get(id);
            boolean validTransition = (current.estado() == State.REGISTRADO
                    && (next == State.EN_CONSULTA || next == State.ALTA))
                    || (current.estado() == State.EN_CONSULTA && next == State.ALTA);
            if (!validTransition) {
                throw new IllegalStateException(
                        "Transición inválida: " + current.estado() + " -> " + next);
            }

            Instant now = clock.instant();
            Instant firstConsult = next == State.EN_CONSULTA ? now : current.primeraConsulta();
            Visit updated = new Visit(
                    id,
                    current.paciente(),
                    current.nivel(),
                    current.slaMinutos(),
                    next,
                    current.fechaRegistro(),
                    now,
                    firstConsult,
                    current.escalado(),
                    versions.incrementAndGet());
            visits.put(id, updated);
            publish(updated, next == State.ALTA ? "paciente_alta" : "paciente_en_consulta");
            return updated;
        }

        public synchronized int escalateDue() {
            int escalatedCount = 0;
            Instant now = clock.instant();
            for (Visit current : List.copyOf(visits.values())) {
                boolean due = current.estado() == State.REGISTRADO
                        && !current.escalado()
                        && now.isAfter(current.fechaRegistro().plusSeconds(current.slaMinutos() * 60L));
                if (!due) {
                    continue;
                }
                Visit updated = new Visit(
                        current.id(),
                        current.paciente(),
                        current.nivel(),
                        current.slaMinutos(),
                        current.estado(),
                        current.fechaRegistro(),
                        current.fechaEstado(),
                        current.primeraConsulta(),
                        true,
                        versions.incrementAndGet());
                visits.put(updated.id(), updated);
                publish(updated, "paciente_escalado");
                escalatedCount++;
            }
            return escalatedCount;
        }

        public List<Event> events() {
            return List.copyOf(events);
        }

        public Collection<Visit> all() {
            return List.copyOf(visits.values());
        }

        private void publish(Visit visit, String type) {
            events.add(new Event(
                    UUID.randomUUID(),
                    visit.id(),
                    visit.version(),
                    type,
                    visit.nivel(),
                    visit.estado(),
                    visit.escalado(),
                    clock.instant(),
                    "domain-test"));
        }

        private int slaMinutes(Level level) {
            return switch (level) {
                case CRITICO -> 5;
                case URGENTE -> 10;
                case URGENTE_2 -> 30;
                case NO_URGENTE -> 60;
                case NO_URGENTE_2 -> 120;
            };
        }
    }
}
