package com.vidacruz.triage;

import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.params.provider.Arguments.arguments;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/** Acceptance-level domain checks derived from RF-01, RN-01, RN-02 and RF-02. */
class TriageAcceptanceTest {
    private static Triage.Input input(int hr, int sys, int dia, int spo2, double temp, int pain, int gcs, String complaint) {
        return new Triage.Input("Caso Uno", 40, hr, sys, dia, spo2, temp, pain, gcs, complaint);
    }

    @Test
    void rejectsMissingFieldsThatCouldOtherwiseDeserializeToValidZeroes() {
        Triage.Input missingAge = new Triage.Input("Caso Uno", null, 70, 115, 75, 99, 36.4, 0, 15, "Dolor");
        Triage.Input missingPain = new Triage.Input("Caso Uno", 40, 70, 115, 75, 99, 36.4, null, 15, "Dolor");
        assertEquals("edad es obligatorio", assertThrows(IllegalArgumentException.class,
                () -> Triage.validate(missingAge)).getMessage());
        assertEquals("dolor es obligatorio", assertThrows(IllegalArgumentException.class,
                () -> Triage.validate(missingPain)).getMessage());
    }

    static Stream<org.junit.jupiter.params.provider.Arguments> missingRequiredFields() {
        return Stream.of(
                arguments(new Triage.Input(null, 40, 70, 115, 75, 99, 36.4, 0, 15, "Dolor")),
                arguments(new Triage.Input("Caso Uno", null, 70, 115, 75, 99, 36.4, 0, 15, "Dolor")),
                arguments(new Triage.Input("Caso Uno", 40, null, 115, 75, 99, 36.4, 0, 15, "Dolor")),
                arguments(new Triage.Input("Caso Uno", 40, 70, null, 75, 99, 36.4, 0, 15, "Dolor")),
                arguments(new Triage.Input("Caso Uno", 40, 70, 115, null, 99, 36.4, 0, 15, "Dolor")),
                arguments(new Triage.Input("Caso Uno", 40, 70, 115, 75, null, 36.4, 0, 15, "Dolor")),
                arguments(new Triage.Input("Caso Uno", 40, 70, 115, 75, 99, null, 0, 15, "Dolor")),
                arguments(new Triage.Input("Caso Uno", 40, 70, 115, 75, 99, 36.4, null, 15, "Dolor")),
                arguments(new Triage.Input("Caso Uno", 40, 70, 115, 75, 99, 36.4, 0, null, "Dolor")),
                arguments(new Triage.Input("Caso Uno", 40, 70, 115, 75, 99, 36.4, 0, 15, null))
        );
    }

    @ParameterizedTest
    @MethodSource("missingRequiredFields")
    void rejectsEveryMissingRequiredRegistrationField(Triage.Input input) {
        assertThrows(IllegalArgumentException.class, () -> Triage.validate(input));
    }

    static Stream<org.junit.jupiter.params.provider.Arguments> invalidNumericRanges() {
        return Stream.of(
                arguments(-1, 70, 115, 75, 99, 36.4, 0, 15),
                arguments(121, 70, 115, 75, 99, 36.4, 0, 15),
                arguments(40, 19, 115, 75, 99, 36.4, 0, 15),
                arguments(40, 251, 115, 75, 99, 36.4, 0, 15),
                arguments(40, 70, 59, 30, 99, 36.4, 0, 15),
                arguments(40, 70, 261, 30, 99, 36.4, 0, 15),
                arguments(40, 70, 180, 29, 99, 36.4, 0, 15),
                arguments(40, 70, 180, 161, 99, 36.4, 0, 15),
                arguments(40, 70, 115, 75, 69, 36.4, 0, 15),
                arguments(40, 70, 115, 75, 101, 36.4, 0, 15),
                arguments(40, 70, 115, 75, 99, 33.9, 0, 15),
                arguments(40, 70, 115, 75, 99, 42.1, 0, 15),
                arguments(40, 70, 115, 75, 99, 36.4, -1, 15),
                arguments(40, 70, 115, 75, 99, 36.4, 11, 15),
                arguments(40, 70, 115, 75, 99, 36.4, 0, 2),
                arguments(40, 70, 115, 75, 99, 36.4, 0, 16)
        );
    }

    @ParameterizedTest
    @MethodSource("invalidNumericRanges")
    void rejectsValuesOutsideEveryNumericRange(int edad, int hr, int systolic,
                                                int diastolic, int spo2, double temperature, int pain, int gcs) {
        Triage.Input candidate = new Triage.Input("Caso Uno", edad, hr, systolic, diastolic, spo2,
                temperature, pain, gcs, "Dolor");
        assertThrows(IllegalArgumentException.class, () -> Triage.validate(candidate));
    }

    @Test
    void acceptsInclusiveNumericRangeEndpointsWhenPressureOrderingIsValid() {
        assertDoesNotThrow(() -> Triage.validate(new Triage.Input(
                "Caso Uno", 0, 20, 60, 30, 70, 34.0, 0, 3, "Dolor")));
        assertDoesNotThrow(() -> Triage.validate(new Triage.Input(
                "Caso Uno", 120, 250, 260, 160, 100, 42.0, 10, 15, "Dolor")));
    }

    @Test
    void rejectsEqualOrInvertedBloodPressureAndBlankRequiredText() {
        assertThrows(IllegalArgumentException.class, () -> Triage.validate(
                new Triage.Input("Caso Uno", 40, 70, 100, 100, 99, 36.4, 0, 15, "Dolor")));
        assertThrows(IllegalArgumentException.class, () -> Triage.validate(
                new Triage.Input("Caso Uno", 40, 70, 100, 110, 99, 36.4, 0, 15, "Dolor")));
        assertThrows(IllegalArgumentException.class, () -> Triage.validate(
                new Triage.Input("   ", 40, 70, 115, 75, 99, 36.4, 0, 15, "Dolor")));
        assertThrows(IllegalArgumentException.class, () -> Triage.validate(
                new Triage.Input("Caso Uno", 40, 70, 115, 75, 99, 36.4, 0, 15, "  ")));
    }

    static Stream<org.junit.jupiter.params.provider.Arguments> classificationBoundaries() {
        return Stream.of(
                arguments(39, 120, 80, 99, 36.5, 2, 15, "Dolor", Triage.Level.CRITICO),
                arguments(40, 120, 80, 99, 36.5, 2, 15, "Dolor", Triage.Level.NO_URGENTE),
                arguments(89, 120, 80, 99, 36.5, 2, 15, "Dolor", Triage.Level.NO_URGENTE),
                arguments(90, 120, 80, 99, 36.5, 2, 15, "Dolor", Triage.Level.URGENTE_2),
                arguments(120, 120, 80, 99, 36.5, 2, 15, "Dolor", Triage.Level.URGENTE_2),
                arguments(121, 120, 80, 99, 36.5, 2, 15, "Dolor", Triage.Level.CRITICO),
                arguments(72, 120, 80, 89, 36.5, 2, 15, "Dolor", Triage.Level.CRITICO),
                arguments(72, 120, 80, 90, 36.5, 2, 15, "Dolor", Triage.Level.URGENTE),
                arguments(72, 120, 80, 93, 36.5, 2, 15, "Dolor", Triage.Level.URGENTE),
                arguments(72, 120, 80, 94, 36.5, 2, 15, "Dolor", Triage.Level.NO_URGENTE),
                arguments(72, 89, 80, 99, 36.5, 2, 15, "Dolor", Triage.Level.CRITICO),
                arguments(72, 90, 80, 99, 36.5, 2, 15, "Dolor", Triage.Level.URGENTE),
                arguments(72, 100, 80, 99, 36.5, 2, 15, "Dolor", Triage.Level.URGENTE),
                arguments(72, 101, 80, 99, 36.5, 2, 15, "Dolor", Triage.Level.NO_URGENTE),
                arguments(72, 120, 80, 99, 38.0, 2, 15, "Dolor", Triage.Level.URGENTE_2),
                arguments(72, 120, 80, 99, 38.49, 2, 15, "Dolor", Triage.Level.URGENTE_2),
                arguments(72, 120, 80, 99, 38.5, 2, 15, "Dolor", Triage.Level.URGENTE),
                arguments(72, 120, 80, 99, 36.5, 7, 15, "Dolor", Triage.Level.URGENTE_2),
                arguments(72, 120, 80, 99, 36.5, 2, 8, "Dolor", Triage.Level.CRITICO),
                arguments(72, 120, 80, 99, 36.5, 2, 9, "Dolor", Triage.Level.URGENTE),
                arguments(72, 120, 80, 99, 36.5, 2, 13, "Dolor", Triage.Level.URGENTE),
                arguments(72, 120, 80, 99, 36.5, 2, 14, "Dolor", Triage.Level.NO_URGENTE)
        );
    }

    @ParameterizedTest
    @MethodSource("classificationBoundaries")
    void classifiesEveryOrderedThreshold(int hr, int sys, int dia, int spo2, double temp, int pain, int gcs,
                                         String complaint, Triage.Level expected) {
        assertEquals(expected, Triage.classify(input(hr, sys, dia, spo2, temp, pain, gcs, complaint)));
    }

    @Test
    void recognizesAdministrativePhrasesAfterCaseAndWhitespaceNormalization() {
        for (String phrase : new String[]{"documentos", "recolección de resultados", "renovación de recetario", "vacunación", "seguimiento"}) {
            assertEquals(Triage.Level.NO_URGENTE_2,
                    Triage.classify(input(70, 115, 75, 99, 36.4, 0, 15, "  " + phrase.toUpperCase() + "  ")),
                    phrase);
        }
        assertEquals(Triage.Level.NO_URGENTE,
                Triage.classify(input(70, 115, 75, 99, 36.4, 0, 15, "Necesito renovación de recetario")));
    }

    @Test
    void normalizesAdministrativeComplaintToUnicodeNfc() {
        String decomposed = "recoleccio\u0301n de resultados";
        assertEquals(Triage.Level.NO_URGENTE_2,
                Triage.classify(input(70, 115, 75, 99, 36.4, 0, 15, decomposed)));
    }

    @Test
    void validatesNameByUnicodeCodePointCount() {
        String fiftyOneSupplementaryCharacters = "😀".repeat(51);
        Triage.Input p = new Triage.Input(fiftyOneSupplementaryCharacters, 40, 70, 115, 75, 99, 36.4, 0, 15, "Dolor");
        assertDoesNotThrow(() -> Triage.validate(p));
    }

    @Test
    void enforcesLifecycleAndEscalationDeadlineStrictlyAfterSla() {
        MutableClock clock = new MutableClock();
        Triage.Store store = new Triage.Store(clock);
        Triage.Visit registered = store.register(input(130, 180, 110, 97, 36.8, 8, 15, "Dolor torácico"));
        assertEquals(5, registered.slaMinutos());
        clock.advance(Duration.ofMinutes(5));
        assertEquals(0, store.escalateDue(), "deadline equality remains within SLA");
        clock.advance(Duration.ofNanos(1));
        assertEquals(1, store.escalateDue());
        assertEquals(0, store.escalateDue());
        assertTrue(store.get(registered.id()).escalado());

        Triage.Visit consult = store.transition(registered.id(), Triage.State.EN_CONSULTA);
        assertNotNull(consult.primeraConsulta());
        Triage.Visit discharged = store.transition(registered.id(), Triage.State.ALTA);
        assertEquals(consult.primeraConsulta(), discharged.primeraConsulta());
        assertTrue(discharged.escalado());
        assertThrows(IllegalStateException.class, () -> store.transition(registered.id(), Triage.State.ALTA));
    }

    @Test
    void directDischargeHasNoFirstConsultation() {
        Triage.Store store = new Triage.Store(new MutableClock());
        Triage.Visit registered = store.register(input(72, 120, 80, 99, 36.5, 2, 15, "Dolor"));
        assertNull(store.transition(registered.id(), Triage.State.ALTA).primeraConsulta());
    }

    @Test
    void lifecycleAllowsOnlyTheThreeSpecifiedTransitions() {
        for (Triage.State source : Triage.State.values()) {
            for (Triage.State target : Triage.State.values()) {
                Triage.Store store = new Triage.Store(new MutableClock());
                Triage.Visit visit = store.register(
                        input(72, 120, 80, 99, 36.5, 2, 15, "Dolor"));
                if (source == Triage.State.EN_CONSULTA || source == Triage.State.ALTA) {
                    visit = store.transition(visit.id(), source == Triage.State.ALTA
                            ? Triage.State.ALTA
                            : Triage.State.EN_CONSULTA);
                }
                boolean allowed = (source == Triage.State.REGISTRADO
                        && (target == Triage.State.EN_CONSULTA || target == Triage.State.ALTA))
                        || (source == Triage.State.EN_CONSULTA && target == Triage.State.ALTA);
                if (allowed) {
                    assertEquals(target, store.transition(visit.id(), target).estado());
                } else {
                    Triage.Visit before = visit;
                    assertThrows(IllegalStateException.class, () -> store.transition(before.id(), target));
                    assertEquals(source, store.get(visit.id()).estado());
                    assertEquals(visit.version(), store.get(visit.id()).version());
                }
            }
        }
    }

    private static final class MutableClock extends Clock {
        private Instant now = Instant.parse("2026-10-29T00:00:00Z");
        void advance(Duration duration) { now = now.plus(duration); }
        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return now; }
    }
}
