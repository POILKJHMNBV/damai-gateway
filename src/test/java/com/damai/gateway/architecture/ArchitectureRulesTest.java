package com.damai.gateway.architecture;

import com.tngtech.archunit.base.DescribedPredicate;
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
            "java.sql.",
            "javax.sql.",
            "org.springframework.jdbc.",
            "jakarta.persistence.",
            "javax.persistence.",
            "org.hibernate.",
            "org.mybatis.",
            "org.apache.ibatis.",
            "org.apache.dubbo.",
            "com.alibaba.dubbo.");

    private static final Set<String> FORBIDDEN_REQUEST_STATE_TYPES = Set.of(
            "java.lang.ThreadLocal",
            "java.lang.InheritableThreadLocal");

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
    void outboundPortContractsRemainFrameworkFree() {
        // 出站端口及其不可变结果只能使用 Java/领域类型，真实持久化技术必须留到 adapter。
        ArchRule rule = classes()
                .that().resideInAPackage("..application.port.out..")
                .should().onlyDependOnClassesThat()
                .resideInAnyPackage(
                        "java..",
                        "com.damai.gateway.application.port.out..",
                        "com.damai.gateway.domain..")
                .allowEmptyShould(true);

        rule.check(importer.importPackages(BASE_PACKAGE));
    }

    @Test
    void applicationDoesNotDependOnInboundAdaptersOrRuntimeFrameworks() {
        // 应用层只表达用例编排和端口契约，不能把请求框架或外部运行时带入核心边界。
        ArchRule rule = noClasses()
                .that().resideInAPackage("..application..")
                .should().dependOnClassesThat(applicationForbiddenDependency())
                .allowEmptyShould(true);

        rule.check(importer.importPackages(BASE_PACKAGE));
    }

    @Test
    void applicationModelDependsOnlyOnJavaAndDomainClasses() {
        // application model 是应用边界的只读读模型，不能把 Spring、HTTP 或任何 adapter 类型带入核心。
        ArchRule rule = classes()
                .that().resideInAPackage("..application.model..")
                .should().onlyDependOnClassesThat()
                .resideInAnyPackage("java..", "com.damai.gateway.domain..")
                .allowEmptyShould(true);

        rule.check(importer.importPackages(BASE_PACKAGE));
    }

    @Test
    void interfacesDoNotDependOnOutboundPorts() {
        // 入站适配器可以调用入站端口，但不能绕过应用用例直接取得 Redis/Kafka 等出站能力。
        ArchRule rule = noClasses()
                .that().resideInAPackage("..interfaces..")
                .should().dependOnClassesThat().resideInAPackage("..application.port.out..")
                .allowEmptyShould(true);

        rule.check(importer.importPackages(BASE_PACKAGE));
    }

    @Test
    void runtimeRecoveryUseCaseImplementationsStayInApplicationServices() {
        // 生命周期 adapter 只能调用入站端口；恢复编排及同一 snapshot 持有者必须属于 application service。
        ArchRule rule = classes()
                .that().areAssignableTo(
                        com.damai.gateway.application.port.in.routing.GatewayRuntimeSnapshotRecoveryUseCase.class)
                .and().areNotInterfaces()
                .should().resideInAPackage("..application.service..")
                .allowEmptyShould(false);

        rule.check(importer.importPackages(BASE_PACKAGE));
    }

    @Test
    void auditRecordingUseCaseImplementationsStayInApplicationServices() {
        // interfaces 只调用入站用例；审计出站接纳与缺省不可用策略属于 application service。
        ArchRule rule = classes()
                .that().areAssignableTo(
                        com.damai.gateway.application.port.in.audit.AuditRecordingUseCase.class)
                .and().areNotInterfaces()
                .should().resideInAPackage("..application.service..")
                .allowEmptyShould(false);

        rule.check(importer.importPackages(BASE_PACKAGE));
    }

    @Test
    void applicationServicesMayDependOnPortsAndDomainAndMayRemainEmpty() {
        // 路由校验是应用服务职责；仅放行其确定性 JSON/schema/JCS 库，不扩大到运行时框架。
        ArchRule rule = classes()
                .that().resideInAPackage("..application.service..")
                .should().onlyDependOnClassesThat()
                .resideInAnyPackage(
                        "java..",
                        "com.damai.gateway.application.service..",
                        "com.damai.gateway.application.port.in..",
                        "com.damai.gateway.application.port.out..",
                        "com.damai.gateway.application.model..",
                        "com.damai.gateway.domain..",
                        "com.fasterxml.jackson..",
                        "com.networknt.schema..",
                        "org.erdtman.jcs..")
                .allowEmptyShould(true);

        rule.check(importer.importPackages(BASE_PACKAGE));
    }

    @Test
    void inboundPortsDoNotContainApplicationImplementations() {
        // 入站端口只能表达可调用契约和值；实现、校验器和规范化器必须留在 application.service。
        var imported = importer.importPackages(BASE_PACKAGE);
        noClasses().that().resideInAPackage("..application.port.in..")
                .should().haveSimpleNameEndingWith("Service")
                .allowEmptyShould(true)
                .check(imported);
        noClasses().that().resideInAPackage("..application.port.in..")
                .should().haveSimpleNameEndingWith("Validator")
                .allowEmptyShould(true)
                .check(imported);
        noClasses().that().resideInAPackage("..application.port.in..")
                .should().haveSimpleNameEndingWith("Canonicalizer")
                .allowEmptyShould(true)
                .check(imported);
    }

    @Test
    void infrastructureDoesNotDependOnApplicationServicesOrInterfaces() {
        // 基础设施只能实现端口并连接外部系统，禁止反向依赖应用服务或入站适配器。
        ArchRule rule = noClasses()
                .that().resideInAPackage("..infrastructure..")
                .should().dependOnClassesThat()
                .resideInAnyPackage("..application.service..", "..interfaces..")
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
    void productionCodeDoesNotUseRequestThreadLocals() {
        ArchRule rule = noClasses()
                .that().resideInAPackage("com.damai.gateway..")
                .should().dependOnClassesThat(requestStateType())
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

    private static DescribedPredicate<JavaClass> applicationForbiddenDependency() {
        return new DescribedPredicate<>("a forbidden application dependency") {
            @Override
            public boolean test(JavaClass javaClass) {
                String className = javaClass.getName();
                return className.startsWith("org.springframework.web.reactive.")
                        || className.startsWith("org.springframework.web.server.")
                        || className.startsWith("org.springframework.http.")
                        || className.startsWith("org.springframework.cloud.gateway.")
                        || className.startsWith("org.springframework.data.redis.")
                        || className.startsWith("io.lettuce.core.")
                        || className.startsWith("reactor.")
                        || className.startsWith("org.springframework.kafka.")
                        || className.startsWith("org.apache.kafka.")
                        || className.startsWith("com.alibaba.nacos.")
                        || className.startsWith("com.alibaba.cloud.nacos.")
                        || className.startsWith("com.damai.gateway.interfaces.")
                        || className.startsWith("com.damai.gateway.infrastructure.");
            }
        };
    }

    private static DescribedPredicate<JavaClass> forbiddenProductionFramework() {
        return new DescribedPredicate<>("a forbidden production framework") {
            @Override
            public boolean test(JavaClass javaClass) {
                String className = javaClass.getName();
                return FORBIDDEN_PRODUCTION_PACKAGES.stream().anyMatch(className::startsWith);
            }
        };
    }

    private static DescribedPredicate<JavaClass> requestStateType() {
        return new DescribedPredicate<>("a request ThreadLocal type") {
            @Override
            public boolean test(JavaClass javaClass) {
                String className = javaClass.getName();
                return FORBIDDEN_REQUEST_STATE_TYPES.stream()
                        .anyMatch(type -> className.equals(type) || className.startsWith(type + "$"));
            }
        };
    }

    private static DescribedPredicate<JavaClass> httpApi() {
        return new DescribedPredicate<>("an HTTP API") {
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
