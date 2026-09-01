package com.damai.gateway.interfaces.config;

import com.damai.gateway.application.port.in.audit.AuditRecordingResult;
import com.damai.gateway.application.port.in.audit.AuditRecordingStatus;
import com.damai.gateway.application.port.in.audit.AuditRecordingUseCase;
import com.damai.gateway.application.port.in.audit.RecordAuditEventCommand;
import com.damai.gateway.application.port.in.routing.ActivationOutcome;
import com.damai.gateway.application.port.in.routing.GatewayRuntimeSnapshotRecoveryResult;
import com.damai.gateway.application.port.in.routing.GatewayRuntimeSnapshotRecoveryStatus;
import com.damai.gateway.application.port.in.routing.GatewayRuntimeSnapshotRecoveryUseCase;
import com.damai.gateway.application.port.in.routing.PublicationExecutionStatus;
import com.damai.gateway.application.port.in.routing.PublishRoutePolicyCommand;
import com.damai.gateway.application.port.in.routing.RoutePolicyActivationResult;
import com.damai.gateway.application.port.in.routing.RoutePolicyPublicationResult;
import com.damai.gateway.application.port.in.routing.RoutePolicyPublicationUseCase;
import com.damai.gateway.application.port.in.routing.RoutePolicySourceEvent;
import com.damai.gateway.application.port.in.routing.RoutePolicySourceEventStatus;
import com.damai.gateway.domain.audit.AuditDecisionCode;
import com.damai.gateway.domain.audit.AuditEventType;
import com.damai.gateway.domain.audit.ControlPlaneAuditEvent;
import com.damai.gateway.domain.audit.ControlPlaneAuditOperation;
import com.damai.gateway.domain.audit.ControlPlaneAuditOutcome;
import com.damai.gateway.domain.audit.ControlPlaneAuditSourceReference;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.EventListener;
import org.springframework.boot.context.event.ApplicationReadyEvent;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CompletionStage;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * 路由策略来源事件与启动恢复的入站协调器。
 *
 * <p>本类只依赖 application 入站用例：AVAILABLE 事件计算来源键并委托发布，无候选事件
 * 仅观测；启动恢复只调用恢复用例。它不读取持久化端口、不验证策略、不修改 snapshot，
 * 所有异步完成和失败都通过有界状态指标、安全日志及必要的控制面审计被观察。</p>
 */
public final class RoutePolicySourceEventCoordinator {

    /** 来源事件观测计数器；tag 仅为固定 status/outcome。 */
    public static final String SOURCE_OBSERVATION_METRIC = "damai.gateway.route.policy.source.events";
    /** 启动恢复观测计数器；tag 仅为固定 outcome。 */
    public static final String RECOVERY_OBSERVATION_METRIC = "damai.gateway.route.policy.recovery";
    /** 审计接纳观测计数器；tag 仅为固定 AuditRecordingStatus。 */
    public static final String AUDIT_OBSERVATION_METRIC = "damai.gateway.route.policy.audit.recording";
    /** 审计事实映射失败的独立低基数状态；此状态不表示审计出口失败。 */
    public static final String FACT_MAPPING_FAILURE = "FACT_MAPPING_FAILURE";

    private static final Logger LOGGER = LoggerFactory.getLogger(RoutePolicySourceEventCoordinator.class);

    /** 发布用例；协调器不接触其任何出站依赖。 */
    private final RoutePolicyPublicationUseCase publicationUseCase;
    /** 启动恢复入站用例；持久化读取封装在 application 内部。 */
    private final GatewayRuntimeSnapshotRecoveryUseCase recoveryUseCase;
    /** 控制面审计入站用例；T080 缺席时显式报告 unavailable。 */
    private final AuditRecordingUseCase auditRecordingUseCase;
    /** Micrometer 低基数指标注册器。 */
    private final MeterRegistry meterRegistry;
    /** 来源事件 V1 幂等键生成器。 */
    private final SourceEventIdempotencyKeyFactory keyFactory;
    /** 来源审计引用映射器；默认使用固定算法，测试可注入失败以验证失败归属。 */
    private final Function<String, ControlPlaneAuditSourceReference> sourceReferenceFactory;

    /**
     * 创建协调器并固定所有 application 入站依赖。
     *
     * @param publicationUseCase 异步发布入站用例
     * @param recoveryUseCase 异步启动恢复入站用例
     * @param auditRecordingUseCase 单次有界审计接纳用例
     * @param meterRegistry 低基数指标注册器
     * @param keyFactory 来源事件键生成器
     */
    public RoutePolicySourceEventCoordinator(
            RoutePolicyPublicationUseCase publicationUseCase,
            GatewayRuntimeSnapshotRecoveryUseCase recoveryUseCase,
            AuditRecordingUseCase auditRecordingUseCase,
            MeterRegistry meterRegistry,
            SourceEventIdempotencyKeyFactory keyFactory) {
        this(publicationUseCase, recoveryUseCase, auditRecordingUseCase, meterRegistry, keyFactory,
                ControlPlaneAuditSourceReference::fromSourceId);
    }

    /**
     * 创建可替换来源引用映射器的协调器构造器，仅用于同包失败序列测试。
     *
     * @param publicationUseCase 异步发布入站用例
     * @param recoveryUseCase 异步启动恢复入站用例
     * @param auditRecordingUseCase 单次有界审计接纳用例
     * @param meterRegistry 低基数指标注册器
     * @param keyFactory 来源事件键生成器
     * @param sourceReferenceFactory 来源 sourceId 到安全引用的确定性映射器
     */
    RoutePolicySourceEventCoordinator(
            RoutePolicyPublicationUseCase publicationUseCase,
            GatewayRuntimeSnapshotRecoveryUseCase recoveryUseCase,
            AuditRecordingUseCase auditRecordingUseCase,
            MeterRegistry meterRegistry,
            SourceEventIdempotencyKeyFactory keyFactory,
            Function<String, ControlPlaneAuditSourceReference> sourceReferenceFactory) {
        this.publicationUseCase = Objects.requireNonNull(publicationUseCase, "publicationUseCase must not be null");
        this.recoveryUseCase = Objects.requireNonNull(recoveryUseCase, "recoveryUseCase must not be null");
        this.auditRecordingUseCase = Objects.requireNonNull(auditRecordingUseCase, "auditRecordingUseCase must not be null");
        this.meterRegistry = Objects.requireNonNull(meterRegistry, "meterRegistry must not be null");
        this.keyFactory = Objects.requireNonNull(keyFactory, "keyFactory must not be null");
        this.sourceReferenceFactory = Objects.requireNonNull(
                sourceReferenceFactory, "sourceReferenceFactory must not be null");
    }

    /**
     * 消费 Nacos/local 发布的框架无关来源事件。
     *
     * @param event 有界但未经策略校验的来源事件
     */
    @EventListener
    public void onSourceEvent(RoutePolicySourceEvent event) {
        Objects.requireNonNull(event, "event must not be null");
        if (event.status() != RoutePolicySourceEventStatus.AVAILABLE) {
            observeSourceWithoutCandidate(event);
            return;
        }

        PublishRoutePolicyCommand command = new PublishRoutePolicyCommand(
                event.candidate().orElseThrow(), keyFactory.create(event).orElseThrow());
        CompletionStage<RoutePolicyPublicationResult> stage;
        try {
            stage = publicationUseCase.publish(command);
        } catch (RuntimeException failure) {
            observePublicationFailure(event);
            return;
        }
        if (stage == null) {
            observePublicationFailure(event);
            return;
        }
        try {
            stage.handle((result, failure) -> {
                observePublicationCompletionSafely(event, result, failure);
                return null;
            });
        } catch (RuntimeException registrationFailure) {
            observePublicationFailure(event);
        }
    }

    /**
     * Spring 就绪时触发一次非阻塞启动恢复；方法从不等待恢复 CompletionStage。
     */
    @EventListener(ApplicationReadyEvent.class)
    public void recoverOnApplicationReady() {
        CompletionStage<GatewayRuntimeSnapshotRecoveryResult> stage;
        try {
            stage = recoveryUseCase.recoverLastKnownGood();
        } catch (RuntimeException failure) {
            observeRecoveryFailure();
            return;
        }
        if (stage == null) {
            observeRecoveryFailure();
            return;
        }
        try {
            stage.handle((result, failure) -> {
                observeRecoveryCompletionSafely(result, failure);
                return null;
            });
        } catch (RuntimeException registrationFailure) {
            observeRecoveryFailure();
        }
    }

    /** 无候选状态绝不生成 key 或调用发布，只记录保留旧快照的固定观测与审计事实。 */
    private void observeSourceWithoutCandidate(RoutePolicySourceEvent event) {
        recordSourceMetric(event.status(), "RETAINED");
        LOGGER.warn("route-policy source event retained the current snapshot status={} sequence={}",
                event.status(), event.sequence());
        ControlPlaneAuditOutcome outcome = switch (event.status()) {
            case EMPTY -> ControlPlaneAuditOutcome.SOURCE_EMPTY;
            case REJECTED -> ControlPlaneAuditOutcome.SOURCE_REJECTED;
            case UNAVAILABLE -> ControlPlaneAuditOutcome.SOURCE_UNAVAILABLE;
            case AVAILABLE -> throw new IllegalStateException("AVAILABLE must be published");
        };
        recordAudit(() -> sourceAuditEvent(event, outcome, null));
    }

    /** 包裹异步发布回调，防止观测代码异常再次形成无人观察的 CompletionStage 失败。 */
    private void observePublicationCompletionSafely(
            RoutePolicySourceEvent event, RoutePolicyPublicationResult result, Throwable failure) {
        try {
            if (failure != null || result == null) {
                observePublicationFailure(event);
                return;
            }
            observePublicationResult(event, result);
        } catch (RuntimeException observationFailure) {
            observePublicationFailure(event);
        }
    }

    /** 将发布执行态和终态映射为固定低基数观测；IN_PROGRESS 不伪造终态审计。 */
    private void observePublicationResult(RoutePolicySourceEvent event, RoutePolicyPublicationResult result) {
        if (result.status() == PublicationExecutionStatus.IN_PROGRESS) {
            recordSourceMetric(RoutePolicySourceEventStatus.AVAILABLE, "IN_PROGRESS");
            LOGGER.info("route-policy source publication observed status=AVAILABLE outcome=IN_PROGRESS sequence={}",
                    event.sequence());
            return;
        }
        RoutePolicyActivationResult terminal = result.terminalResult().orElseThrow();
        ActivationOutcome outcome = terminal.outcome();
        recordSourceMetric(RoutePolicySourceEventStatus.AVAILABLE, outcome.name());
        LOGGER.info("route-policy source publication observed status=AVAILABLE outcome={} sequence={}",
                outcome, event.sequence());

        ControlPlaneAuditOutcome auditOutcome = switch (outcome) {
            case ACTIVATED -> ControlPlaneAuditOutcome.ACTIVATED;
            case UNCHANGED -> ControlPlaneAuditOutcome.UNCHANGED;
            case REJECTED, CONFLICT -> ControlPlaneAuditOutcome.PUBLICATION_REJECTED;
            case SOURCE_UNAVAILABLE -> ControlPlaneAuditOutcome.PUBLICATION_FAILED;
            // 来源入站只能调用 publish；若返回回滚结果，按契约违例安全降级而不伪造发布事实。
            case ROLLED_BACK -> ControlPlaneAuditOutcome.PUBLICATION_FAILED;
        };
        // ROLLED_BACK 的 revision 属于一次回滚提交，不能伪造成来源发布的提交元数据；
        // 该契约违例只形成依赖失败事实，保留真实 snapshot 的职责仍归发布用例。
        RoutePolicyActivationResult auditTerminal = outcome == ActivationOutcome.ROLLED_BACK ? null : terminal;
        recordAudit(() -> sourceAuditEvent(event, auditOutcome, auditTerminal));
    }

    /** 发布同步/异步异常只记录稳定分类，绝不输出异常文本或候选原文。 */
    private void observePublicationFailure(RoutePolicySourceEvent event) {
        recordSourceMetric(RoutePolicySourceEventStatus.AVAILABLE, "FAILURE");
        LOGGER.warn("route-policy source publication failed status=AVAILABLE sequence={}", event.sequence());
        recordAudit(() -> sourceAuditEvent(event, ControlPlaneAuditOutcome.PUBLICATION_FAILED, null));
    }

    /** 包裹异步恢复回调，保证非法返回或观测异常也被收口为固定失败。 */
    private void observeRecoveryCompletionSafely(
            GatewayRuntimeSnapshotRecoveryResult result, Throwable failure) {
        try {
            if (failure != null || result == null) {
                observeRecoveryFailure();
                return;
            }
            observeRecoveryResult(result);
        } catch (RuntimeException observationFailure) {
            observeRecoveryFailure();
        }
    }

    /** 映射恢复矩阵；EMPTY/STALE 只观测，不制造配置变化或拒绝审计。 */
    private void observeRecoveryResult(GatewayRuntimeSnapshotRecoveryResult result) {
        GatewayRuntimeSnapshotRecoveryStatus status = result.status();
        recordRecoveryMetric(status.name());
        LOGGER.info("route-policy startup recovery observed outcome={}", status);
        switch (status) {
            case RECOVERED -> recordAudit(() -> recoveryAuditEvent(
                    ControlPlaneAuditOutcome.RECOVERED, result.recoveredRevision().orElseThrow()));
            case INVALID -> recordAudit(() -> recoveryAuditEvent(
                    ControlPlaneAuditOutcome.RECOVERY_REJECTED, null));
            case STORE_UNAVAILABLE -> recordAudit(() -> recoveryAuditEvent(
                    ControlPlaneAuditOutcome.RECOVERY_FAILED, null));
            case EMPTY, STALE -> {
                // 无持久化变化时仅保留低基数观测，禁止伪造完成审计。
            }
        }
    }

    /** 恢复异常按依赖失败收口，当前 snapshot 的保留语义仍由 application 用例拥有。 */
    private void observeRecoveryFailure() {
        recordRecoveryMetric("FAILURE");
        LOGGER.warn("route-policy startup recovery failed");
        recordAudit(() -> recoveryAuditEvent(ControlPlaneAuditOutcome.RECOVERY_FAILED, null));
    }

    /**
     * 先构造审计事实，再单次调用审计用例；事实映射与出口失败必须归入不同状态。
     *
     * <p>映射失败说明控制面事实尚未成立，不能伪装成出口失败或调用出口；只有事实已构造后，
     * 审计用例抛异常、返回 null 或返回 OUTLET_FAILURE 才能计入出口失败。</p>
     */
    private void recordAudit(Supplier<ControlPlaneAuditEvent> eventSupplier) {
        ControlPlaneAuditEvent event;
        try {
            event = eventSupplier.get();
        } catch (RuntimeException mappingFailure) {
            recordAuditMetric(FACT_MAPPING_FAILURE);
            LOGGER.warn("control-plane audit fact mapping failed status={}", FACT_MAPPING_FAILURE);
            return;
        }

        AuditRecordingStatus status;
        try {
            AuditRecordingResult result = auditRecordingUseCase.record(
                    new RecordAuditEventCommand(event));
            status = result == null ? AuditRecordingStatus.OUTLET_FAILURE : result.status();
        } catch (RuntimeException failure) {
            status = AuditRecordingStatus.OUTLET_FAILURE;
        }
        recordAuditMetric(status.name());
        if (status == AuditRecordingStatus.ACCEPTED) {
            LOGGER.info("control-plane audit admission status={}", status);
        } else {
            LOGGER.warn("control-plane audit admission status={}", status);
        }
    }

    /** 创建来源发布审计事实，只携带真实可读的成对配置元数据与真实 revision。 */
    private ControlPlaneAuditEvent sourceAuditEvent(
            RoutePolicySourceEvent event,
            ControlPlaneAuditOutcome outcome,
            RoutePolicyActivationResult terminal) {
        String version = null;
        String checksum = null;
        Long revision = null;
        if (terminal != null && terminal.version().isPresent() && terminal.checksum().isPresent()) {
            version = terminal.version().orElseThrow();
            checksum = terminal.checksum().orElseThrow();
        }
        if (terminal != null) {
            revision = terminal.revision().orElse(null);
        }
        Classification classification = classification(outcome);
        return new ControlPlaneAuditEvent(
                UUID.randomUUID().toString(),
                Instant.now(),
                classification.eventType(),
                classification.decisionCode(),
                ControlPlaneAuditOperation.SOURCE_PUBLICATION,
                outcome,
                sourceReferenceFactory.apply(event.sourceId()),
                event.sequence(),
                version,
                checksum,
                revision);
    }

    /** 创建启动恢复事实；恢复入站端口只允许成功结果暴露持久化 revision。 */
    private static ControlPlaneAuditEvent recoveryAuditEvent(ControlPlaneAuditOutcome outcome, Long revision) {
        Classification classification = classification(outcome);
        return new ControlPlaneAuditEvent(
                UUID.randomUUID().toString(),
                Instant.now(),
                classification.eventType(),
                classification.decisionCode(),
                ControlPlaneAuditOperation.STARTUP_RECOVERY,
                outcome,
                null,
                null,
                null,
                null,
                revision);
    }

    /** 固定控制面 outcome 到审计分类的映射，禁止自由文本决策码进入指标或日志。 */
    private static Classification classification(ControlPlaneAuditOutcome outcome) {
        return switch (outcome) {
            case ACTIVATED -> new Classification(AuditEventType.CONFIG_CHANGED, AuditDecisionCode.CONFIG_ACTIVATED);
            case UNCHANGED -> new Classification(AuditEventType.CONFIG_CHANGED, AuditDecisionCode.CONFIG_UNCHANGED);
            case RECOVERED -> new Classification(AuditEventType.CONFIG_CHANGED, AuditDecisionCode.CONFIG_RECOVERED);
            case SOURCE_EMPTY -> new Classification(AuditEventType.CONFIG_REJECTED, AuditDecisionCode.CONFIG_EMPTY);
            case SOURCE_REJECTED, PUBLICATION_REJECTED, RECOVERY_REJECTED ->
                    new Classification(AuditEventType.CONFIG_REJECTED, AuditDecisionCode.CONFIG_REJECTED);
            case SOURCE_UNAVAILABLE, PUBLICATION_FAILED, RECOVERY_FAILED ->
                    new Classification(AuditEventType.DEPENDENCY_FAILURE, AuditDecisionCode.DEPENDENCY_FAILURE);
        };
    }

    /** 记录固定 source status/outcome 组合，不携带 sourceId、版本、checksum、sequence 或异常文本。 */
    private void recordSourceMetric(RoutePolicySourceEventStatus status, String outcome) {
        meterRegistry.counter(SOURCE_OBSERVATION_METRIC,
                "status", status.name(), "outcome", outcome).increment();
    }

    /** 记录固定恢复结果，不携带 revision 或存储异常信息。 */
    private void recordRecoveryMetric(String outcome) {
        meterRegistry.counter(RECOVERY_OBSERVATION_METRIC, "outcome", outcome).increment();
    }

    /** 记录仅包含固定枚举值的审计观测状态，避免把输入或异常文本带入指标。 */
    private void recordAuditMetric(String status) {
        meterRegistry.counter(AUDIT_OBSERVATION_METRIC, "status", status).increment();
    }

    /**
     * 审计分类内部值，只包含两个固定枚举。
     *
     * @param eventType 固定审计事件类型
     * @param decisionCode 固定审计决策码
     */
    private record Classification(AuditEventType eventType, AuditDecisionCode decisionCode) {
    }
}
