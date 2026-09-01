package com.damai.gateway.bootstrap.config;

import com.damai.gateway.application.port.in.audit.AuditRecordingUseCase;
import com.damai.gateway.application.port.in.routing.GatewayRuntimeSnapshotRecoveryUseCase;
import com.damai.gateway.application.port.in.routing.RoutePolicyPublicationUseCase;
import com.damai.gateway.application.port.out.AuditEventPublisher;
import com.damai.gateway.application.port.out.PolicyActivationIdempotencyStore;
import com.damai.gateway.application.port.out.RuntimeSnapshotStore;
import com.damai.gateway.application.service.audit.AuditRecordingService;
import com.damai.gateway.application.service.routing.RoutePolicyPublicationService;
import com.damai.gateway.interfaces.config.RoutePolicySourceEventCoordinator;
import com.damai.gateway.interfaces.config.SourceEventIdempotencyKeyFactory;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 路由策略控制面生产装配边界。
 *
 * <p>真实 runtime store 启用时才组装发布/恢复服务和来源协调器；普通 local/test profile
 * 不会因此连接外部基础设施。审计用例始终存在，T080 缺席时明确使用 unavailable provider。</p>
 */
@Configuration(proxyBeanMethods = false)
public class RoutePolicyControlPlaneConfiguration {

    /**
     * 注册控制面审计用例；未来 T080 提供唯一 publisher 时自动切换到单次有界接纳。
     *
     * @param publisherProvider 可选审计出站 provider
     * @return 始终可注入且不缓存、不重试的审计用例
     */
    @Bean
    public AuditRecordingUseCase auditRecordingUseCase(ObjectProvider<AuditEventPublisher> publisherProvider) {
        AuditEventPublisher publisher = publisherProvider.getIfUnique();
        return publisher == null ? new AuditRecordingService() : new AuditRecordingService(publisher);
    }

    /**
     * 使用 T028 的两个真实存储端口组装 T025 发布与恢复应用服务。
     */
    @Bean
    @ConditionalOnProperty(prefix = "damai.gateway.runtime-store", name = "enabled", havingValue = "true")
    public RoutePolicyPublicationService routePolicyPublicationService(
            RuntimeSnapshotStore snapshotStore,
            PolicyActivationIdempotencyStore idempotencyStore) {
        return new RoutePolicyPublicationService(snapshotStore, idempotencyStore);
    }

    /**
     * 注册 T029 入站协调器；其构造参数只暴露 application 入站用例和观测边界。
     */
    @Bean
    @ConditionalOnProperty(prefix = "damai.gateway.runtime-store", name = "enabled", havingValue = "true")
    public RoutePolicySourceEventCoordinator routePolicySourceEventCoordinator(
            RoutePolicyPublicationUseCase publicationUseCase,
            GatewayRuntimeSnapshotRecoveryUseCase recoveryUseCase,
            AuditRecordingUseCase auditRecordingUseCase,
            MeterRegistry meterRegistry) {
        return new RoutePolicySourceEventCoordinator(
                publicationUseCase,
                recoveryUseCase,
                auditRecordingUseCase,
                meterRegistry,
                new SourceEventIdempotencyKeyFactory());
    }
}
