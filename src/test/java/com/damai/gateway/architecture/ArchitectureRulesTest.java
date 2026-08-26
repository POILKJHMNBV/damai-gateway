package com.damai.gateway.architecture;

import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaMethodCall;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.lang.ArchCondition;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.lang.ConditionEvents;
import com.tngtech.archunit.lang.SimpleConditionEvent;
import org.junit.jupiter.api.Test;

import java.util.Set;
import java.util.concurrent.Future;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

class ArchitectureRulesTest {

    private static final String BASE_PACKAGE = "com.damai.gateway";

    private static final Set<String> FORBIDDEN_PRODUCTION_PACKAGES = Set.of(
            "feign.",
            "org.springframework.cloud.openfeign.",
            "org.springframework.web.client.",
            "redis.clients.jedis.",
            "org.springframework.data.redis.core.RedisTemplate",
            "org.springframework.data.redis.core.StringRedisTemplate",
            "org.springframework.jdbc.",
            "jakarta.persistence.",
            "javax.persistence.",
            "org.mybatis.",
            "org.apache.ibatis.",
            "org.apache.dubbo.");

    private final ClassFileImporter importer = new ClassFileImporter()
            .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS);

    @Test
    void domainDependsOnlyOnJavaAndDomainClasses() {
        ArchRule rule = classes()
                .that().resideInAPackage("..domain..")
                .should().onlyDependOnClassesThat()
                .resideInAnyPackage("java..", "com.damai.gateway.domain..")
                .allowEmptyShould(true);

        rule.check(importer.importPackages(BASE_PACKAGE));
    }

    @Test
    void domainDoesNotDependOnHttpApis() {
        ArchRule rule = noClasses()
                .that().resideInAPackage("..domain..")
                .should().dependOnClassesThat(httpApi())
                .allowEmptyShould(true);

        rule.check(importer.importPackages(BASE_PACKAGE));
    }

    @Test
    void applicationDoesNotDependOnInfrastructure() {
        ArchRule rule = noClasses()
                .that().resideInAPackage("..application..")
                .should().dependOnClassesThat().resideInAPackage("..infrastructure..")
                .allowEmptyShould(true);

        rule.check(importer.importPackages(BASE_PACKAGE));
    }

    @Test
    void domainDoesNotDependOnOuterLayers() {
        ArchRule rule = noClasses()
                .that().resideInAPackage("..domain..")
                .should().dependOnClassesThat()
                .resideInAnyPackage("..application..", "..interfaces..", "..infrastructure..")
                .allowEmptyShould(true);

        rule.check(importer.importPackages(BASE_PACKAGE));
    }

    @Test
    void productionCodeDoesNotUseForbiddenFrameworks() {
        ArchRule rule = noClasses()
                .that().resideInAPackage("com.damai.gateway..")
                .should().dependOnClassesThat(forbiddenProductionFramework())
                .allowEmptyShould(true);

        rule.check(importer.importPackages(BASE_PACKAGE));
    }

    @Test
    void productionCodeDoesNotCallBlockingApis() {
        ArchRule rule = classes()
                .that().resideInAPackage("com.damai.gateway..")
                .should(notCallBlockingApis())
                .allowEmptyShould(true);

        rule.check(importer.importPackages(BASE_PACKAGE));
    }

    private static com.tngtech.archunit.base.DescribedPredicate<JavaClass> forbiddenProductionFramework() {
        return new com.tngtech.archunit.base.DescribedPredicate<>("a forbidden production framework") {
            @Override
            public boolean test(JavaClass javaClass) {
                String className = javaClass.getName();
                return FORBIDDEN_PRODUCTION_PACKAGES.stream().anyMatch(className::startsWith);
            }
        };
    }

    private static com.tngtech.archunit.base.DescribedPredicate<JavaClass> httpApi() {
        return new com.tngtech.archunit.base.DescribedPredicate<>("an HTTP API") {
            @Override
            public boolean test(JavaClass javaClass) {
                String className = javaClass.getName();
                return className.startsWith("java.net.http.")
                        || className.equals("java.net.HttpURLConnection")
                        || className.equals("java.net.URLConnection")
                        || className.startsWith("org.springframework.http.")
                        || className.startsWith("org.springframework.web.")
                        || className.startsWith("org.apache.http.")
                        || className.startsWith("okhttp3.")
                        || className.startsWith("jakarta.servlet.")
                        || className.startsWith("javax.servlet.");
            }
        };
    }

    private static ArchCondition<JavaClass> notCallBlockingApis() {
        return new ArchCondition<>("not call blocking APIs") {
            @Override
            public void check(JavaClass javaClass, ConditionEvents events) {
                for (JavaMethodCall call : javaClass.getMethodCallsFromSelf()) {
                    if (isBlocking(call)) {
                        events.add(SimpleConditionEvent.violated(
                                call,
                                call.getOrigin().getFullName() + " calls blocking API "
                                        + call.getTarget().getFullName()));
                    }
                }
            }
        };
    }

    private static boolean isBlocking(JavaMethodCall call) {
        String owner = call.getTarget().getOwner().getName();
        String method = call.getTarget().getName();

        if (owner.startsWith("reactor.core.publisher.")
                && (method.equals("block") || method.equals("blockOptional"))) {
            return true;
        }
        if (call.getTarget().getOwner().isAssignableTo(Future.class)
                && (method.equals("get") || method.equals("join"))) {
            return true;
        }
        if (owner.equals("java.lang.Thread")
                && (method.equals("sleep") || method.equals("join"))) {
            return true;
        }
        return owner.equals("java.util.concurrent.Semaphore")
                && (method.equals("acquire") || method.equals("acquireUninterruptibly"));
    }
}
