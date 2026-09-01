package com.damai.gateway.bootstrap.config;

import com.damai.gateway.application.port.in.audit.AuditRecordingUseCase;
import com.damai.gateway.application.port.in.routing.GatewayRuntimeSnapshotRecoveryUseCase;
import com.damai.gateway.application.port.in.routing.RoutePolicyPublicationUseCase;
import com.damai.gateway.application.port.out.PolicyActivationIdempotencyStore;
import com.damai.gateway.application.port.out.RuntimeSnapshotStore;
import com.damai.gateway.application.service.audit.AuditRecordingService;
import com.damai.gateway.application.service.routing.RoutePolicyPublicationService;
import com.damai.gateway.infrastructure.redis.RedisPolicyActivationIdempotencyStore;
import com.damai.gateway.infrastructure.redis.RedisRuntimeStoreConfiguration;
import com.damai.gateway.infrastructure.redis.RedisRuntimeSnapshotStore;
import com.damai.gateway.interfaces.config.RoutePolicySourceEventCoordinator;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.data.redis.RedisAutoConfiguration;
import org.springframework.boot.autoconfigure.data.redis.RedisReactiveAutoConfiguration;
import org.springframework.boot.autoconfigure.jackson.JacksonAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static org.assertj.core.api.Assertions.assertThat;

class RoutePolicyControlPlaneConfigurationTest {

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(
                    JacksonAutoConfiguration.class,
                    RedisAutoConfiguration.class,
                    RedisReactiveAutoConfiguration.class))
            .withUserConfiguration(RedisRuntimeStoreConfiguration.class, RoutePolicyControlPlaneConfiguration.class)
            .withBean(MeterRegistry.class, SimpleMeterRegistry::new)
            .withPropertyValues(
                    "damai.gateway.runtime-store.enabled=true",
                    "spring.data.redis.host=127.0.0.1",
                    "spring.data.redis.port=6379");

    @Test
    void constructsTheProductionControlPlaneGraphWithoutTestFakesOrExternalCalls() {
        contextRunner.run(context -> {
            assertThat(context).hasSingleBean(RuntimeSnapshotStore.class);
            assertThat(context).hasSingleBean(PolicyActivationIdempotencyStore.class);
            assertThat(context).hasSingleBean(RoutePolicyPublicationUseCase.class);
            assertThat(context).hasSingleBean(GatewayRuntimeSnapshotRecoveryUseCase.class);
            assertThat(context).hasSingleBean(AuditRecordingUseCase.class);
            assertThat(context).hasSingleBean(RoutePolicySourceEventCoordinator.class);
            assertThat(context.getBean(RuntimeSnapshotStore.class))
                    .isInstanceOf(RedisRuntimeSnapshotStore.class);
            assertThat(context.getBean(PolicyActivationIdempotencyStore.class))
                    .isInstanceOf(RedisPolicyActivationIdempotencyStore.class);
            assertThat(context.getBean(RoutePolicyPublicationUseCase.class))
                    .isInstanceOf(RoutePolicyPublicationService.class);
            assertThat(context.getBean(AuditRecordingUseCase.class))
                    .isInstanceOf(AuditRecordingService.class);
        });
    }
}
