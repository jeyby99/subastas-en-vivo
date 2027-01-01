package com.liveauctions.api;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.library.dependencies.SlicesRuleDefinition.slices;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * GPW-228: the dependency rules of ADR-0003, checked on every build. Each module (auction, payment,
 * user) has a domain, an application layer with its ports, and adapters. A pull request that breaks
 * one of these rules fails the "API - build and tests" job. The allowed exceptions are listed in
 * ADR-0003, section "Automated check".
 */
class HexagonalArchitectureTest {

    private static JavaClasses classes;

    @BeforeAll
    static void importMainClasses() {
        classes = new ClassFileImporter()
                .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
                .importPackages("com.liveauctions.api");
    }

    @Test
    void theDomainIsPlainJava() {
        classes().that().resideInAPackage("..domain..")
                .should().onlyDependOnClassesThat().resideInAnyPackage("java..", "..domain..")
                .because("the business rules must not depend on Spring, JPA or any adapter (ADR-0003)")
                .check(classes);
    }

    @Test
    void theApplicationLayerKnowsOnlyTheDomainAndThePorts() {
        classes().that().resideInAPackage("..application..")
                .should().onlyDependOnClassesThat().resideInAnyPackage("java..", "..domain..", "..application..")
                .because("use cases talk to the outside only through their ports (ADR-0003)")
                .check(classes);
    }

    @Test
    void theAdaptersOfOneModuleDoNotUseTheAdaptersOfAnother() {
        slices().matching("com.liveauctions.api.(*).adapter..")
                .should().notDependOnEachOther()
                .because("modules talk to each other through their ports, not through their adapters")
                .check(classes);
    }

    @Test
    void inboundAdaptersDoNotCallOutboundAdapters() {
        noClasses().that().resideInAPackage("..adapter.in..")
                .should().dependOnClassesThat().resideInAPackage("..adapter.out..")
                .because("a controller or scheduler reaches storage and providers only through a use case")
                .check(classes);
    }

    @Test
    void outboundAdaptersDoNotCallInboundAdapters() {
        noClasses().that().resideInAPackage("..adapter.out..")
                .should().dependOnClassesThat().resideInAPackage("..adapter.in..")
                .check(classes);
    }

    @Test
    void controllersUseInputPortsOnly() {
        noClasses().that().resideInAnyPackage("..adapter.in.web..", "..adapter.in.soap..", "..adapter.in.graphql..")
                .should().dependOnClassesThat().resideInAPackage("..application.port.out..")
                .orShould().dependOnClassesThat().resideInAPackage("..application")
                .because("a controller calls a use case interface, never a service or an output port")
                .check(classes);
    }

    @Test
    void servicesAreCreatedOnlyByTheConfigurationOfTheirModule() {
        classes().that().resideInAPackage("..application").and().haveSimpleNameEndingWith("Service")
                .should().onlyHaveDependentClassesThat().resideInAnyPackage("..application..", "..adapter")
                .because("the configuration class of each module wires the services to their adapters")
                .check(classes);
    }

    @Test
    void sharedCodeDoesNotDependOnUseCasesOrAdapters() {
        noClasses().that().resideInAPackage("com.liveauctions.api.shared..")
                .should().dependOnClassesThat()
                .resideInAnyPackage("com.liveauctions.api.*.application..", "com.liveauctions.api.*.adapter..")
                .check(classes);
    }

    /** GPW-227, criterion 9: a command never decides on data that may be old. */
    @Test
    void commandsAndQueriesUseTheirOwnStoragePorts() {
        noClasses().that().resideInAPackage("..application").and().haveSimpleNameNotEndingWith("QueryService")
                .should().dependOnClassesThat().haveSimpleName("AuctionQueries")
                .because("the query side may lag behind the primary database (ADR-0007)")
                .check(classes);
        noClasses().that().haveSimpleNameEndingWith("QueryService")
                .should().dependOnClassesThat().haveSimpleName("AuctionRepository")
                .orShould().dependOnClassesThat().haveSimpleName("BidRepository")
                .because("queries read through AuctionQueries only (ADR-0007)")
                .check(classes);
    }
}
