package com.vidacruz.triage;

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

@AnalyzeClasses(packages = "com.vidacruz.triage", importOptions = ImportOption.DoNotIncludeTests.class)
class TriageArchitectureTest {
    @ArchTest
    static final ArchRule services_do_not_depend_on_each_other = noClasses()
            .should().dependOnClassesThat().resideInAPackage("com.vidacruz.assistant..");

    @ArchTest
    static final ArchRule triage_domain_model_stays_framework_independent = noClasses()
            .that().haveSimpleName("Triage")
            .should().dependOnClassesThat().resideInAnyPackage(
                    "org.springframework..", "org.apache.kafka..", "io.r2dbc..", "reactor..");
}
