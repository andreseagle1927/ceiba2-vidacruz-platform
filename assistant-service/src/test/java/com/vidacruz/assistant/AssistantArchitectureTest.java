package com.vidacruz.assistant;

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

@AnalyzeClasses(packages = "com.vidacruz.assistant", importOptions = ImportOption.DoNotIncludeTests.class)
class AssistantArchitectureTest {
    @ArchTest
    static final ArchRule services_do_not_depend_on_each_other = noClasses()
            .should().dependOnClassesThat().resideInAPackage("com.vidacruz.triage..");

    @ArchTest
    static final ArchRule protocol_section_value_stays_framework_independent = noClasses()
            .that().haveSimpleName("ProtocolSection")
            .should().dependOnClassesThat().resideInAnyPackage(
                    "org.springframework..", "org.apache.kafka..", "reactor..");
}
