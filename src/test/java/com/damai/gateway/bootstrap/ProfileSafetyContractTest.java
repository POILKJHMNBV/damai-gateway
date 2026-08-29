package com.damai.gateway.bootstrap;

import org.junit.jupiter.api.Test;
import org.springframework.test.context.ActiveProfiles;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 启动 profile 契约测试，固定真实组件开发默认值，同时隔离普通构建测试与外部基础设施。 */
class ProfileSafetyContractTest {

    @Test
    void defaultProfileUsesRealInfrastructureWhileVerifyContextStaysLocal() throws Exception {
        String base = Files.readString(Path.of("src/main/resources/application.yml"));
        String local = Files.readString(Path.of("src/main/resources/application-local.yml"));
        String test = Files.readString(Path.of("src/main/resources/application-test.yml"));
        String production = Files.readString(Path.of("src/main/resources/application-prod.yml"));
        String realInfrastructure = Files.readString(Path.of("src/main/resources/application-real-infra.yml"));
        ActiveProfiles verifyProfiles = GatewayApplicationContextTest.class.getAnnotation(ActiveProfiles.class);

        assertTrue(base.contains("default: real-infra"));
        assertFalse(base.contains("default: local"));
        assertTrue(local.contains("on-profile: local"));
        assertTrue(test.contains("on-profile: test"));
        assertTrue(production.contains("on-profile: prod"));
        assertTrue(realInfrastructure.contains("on-profile: real-infra"));
        assertNotNull(verifyProfiles);
        assertArrayEquals(new String[] {"local"}, verifyProfiles.value());
    }
}
