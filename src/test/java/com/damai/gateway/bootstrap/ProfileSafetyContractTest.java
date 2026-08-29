package com.damai.gateway.bootstrap;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 启动 profile 安全契约测试，防止未显式选择环境时连接开发虚拟机基础设施。 */
class ProfileSafetyContractTest {

    @Test
    void defaultProfileIsLocalAndRealInfrastructureRequiresExplicitActivation() throws Exception {
        String base = Files.readString(Path.of("src/main/resources/application.yml"));
        String realInfrastructure = Files.readString(Path.of("src/main/resources/application-real-infra.yml"));

        assertTrue(base.contains("default: local"));
        assertFalse(base.contains("default: real-infra"));
        assertTrue(realInfrastructure.contains("on-profile: real-infra"));
    }
}
