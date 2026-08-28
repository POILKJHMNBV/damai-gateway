package com.damai.gateway.application;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.lang.ArchRule;
import org.junit.jupiter.api.Test;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

/** 应用出站端口的契约测试，确保外部运行时类型不会穿透应用边界。 */
class OutboundPortsTest {

    private static final String OUTBOUND_PORT_PACKAGE = "com.damai.gateway.application.port.out";

    @Test
    void outboundPortSignaturesExposeOnlyJdkPortAndDomainTypes() {
        JavaClasses outboundTypes = new ClassFileImporter()
                .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
                .importPackages(OUTBOUND_PORT_PACKAGE);

        ArchRule frameworkFreePortRule = classes()
                .that().resideInAPackage("..application.port.out..")
                .should().onlyDependOnClassesThat()
                .resideInAnyPackage(
                        "java..",
                        "com.damai.gateway.application.port.out..",
                        "com.damai.gateway.domain..")
                .allowEmptyShould(true);

        frameworkFreePortRule.check(outboundTypes);
    }
}
