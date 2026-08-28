package com.damai.gateway.application;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.lang.ArchRule;
import org.junit.jupiter.api.Test;

import com.damai.gateway.domain.routing.RoutePolicyBundle;
import com.damai.gateway.application.port.out.RuntimeSnapshotStore;

import java.util.concurrent.CompletionStage;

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

    @Test
    void runtimeSnapshotPortExpressesBoundedHistoryExactLookupAndMonotonicWatermark() throws Exception {
        assertStage("loadLastKnownGood");
        assertStage("loadHistoricalSnapshot", String.class, String.class);
        assertStage("saveLastKnownGood", RoutePolicyBundle.class);
        assertStage("saveHistoricalSnapshot", RoutePolicyBundle.class, int.class);
        assertStage("loadHighestAcceptedVersion");
        assertStage("saveHighestAcceptedVersion", String.class);
    }

    /** 端口契约只允许异步完成信号，避免 adapter 把阻塞存储暴露到应用层。 */
    private static void assertStage(String name, Class<?>... parameterTypes) throws Exception {
        java.lang.reflect.Method method = RuntimeSnapshotStore.class.getMethod(name, parameterTypes);
        org.junit.jupiter.api.Assertions.assertEquals(CompletionStage.class, method.getReturnType());
    }
}
