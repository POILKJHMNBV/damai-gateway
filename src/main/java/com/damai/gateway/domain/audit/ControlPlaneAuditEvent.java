package com.damai.gateway.domain.audit;

import com.damai.gateway.domain.DomainValidation;

import java.time.Instant;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * 配置来源、策略激活和启动恢复产生的控制面审计事实。
 *
 * <p>该模型不包含 HTTP status、traceId、requestId、routeId 或请求态 policyVersion，因而不会
 * 把生命周期事件伪装成请求。sourceId 仅是有界诊断字段，禁止作为指标标签；原始 JSON、地址、
 * 凭据和 checksum 之外的配置内容均没有进入本类型的字段通道。</p>
 *
 * @param eventId 1～128 个安全标识字符的审计事件唯一标识
 * @param occurredAt 事实发生时间
 * @param eventType 控制面事件类型，只允许 CONFIG_CHANGED、CONFIG_REJECTED、DEPENDENCY_FAILURE
 * @param decisionCode 与结果严格对应的稳定决策码
 * @param operation 低基数控制面操作分类
 * @param outcome 低基数控制面结果分类
 * @param sourceId 来源发布操作的有界非敏感诊断标识；启动恢复为空
 * @param sourceSequence 来源发布操作的进程内正序号；启动恢复为空且不得作为 revision
 * @param configVersion 可选的真实候选 SemVer；不可读时为空，禁止伪造
 * @param configChecksum 可选的真实候选小写 SHA-256；必须与 configVersion 同时存在
 * @param revision 已提交或恢复事实的持久化正整数 revision；其他结果为空
 */
public record ControlPlaneAuditEvent(
        String eventId,
        Instant occurredAt,
        AuditEventType eventType,
        AuditDecisionCode decisionCode,
        ControlPlaneAuditOperation operation,
        ControlPlaneAuditOutcome outcome,
        String sourceId,
        Long sourceSequence,
        String configVersion,
        String configChecksum,
        Long revision) implements AuditFact {

    /** 诊断标识只允许不构成 URL、控制字符或结构化日志注入的安全字符。 */
    private static final Pattern SAFE_DIAGNOSTIC_ID = Pattern.compile("[A-Za-z0-9._:-]{1,256}");
    /** 审计事件标识使用更窄的上限，避免下游 key 或日志字段无界增长。 */
    private static final Pattern SAFE_EVENT_ID = Pattern.compile("[A-Za-z0-9._:-]{1,128}");
    /** 来源发布结果集合。 */
    private static final Set<ControlPlaneAuditOutcome> SOURCE_OUTCOMES = Set.of(
            ControlPlaneAuditOutcome.ACTIVATED,
            ControlPlaneAuditOutcome.UNCHANGED,
            ControlPlaneAuditOutcome.SOURCE_EMPTY,
            ControlPlaneAuditOutcome.SOURCE_REJECTED,
            ControlPlaneAuditOutcome.PUBLICATION_REJECTED,
            ControlPlaneAuditOutcome.SOURCE_UNAVAILABLE,
            ControlPlaneAuditOutcome.PUBLICATION_FAILED);

    /** 创建控制面事实，并强制操作、结果、元数据和审计分类保持一致。 */
    public ControlPlaneAuditEvent {
        eventId = DomainValidation.requiredText("eventId", eventId);
        if (!SAFE_EVENT_ID.matcher(eventId).matches()) {
            throw new IllegalArgumentException("eventId must use 1 to 128 safe identifier characters");
        }
        Objects.requireNonNull(occurredAt, "occurredAt must not be null");
        Objects.requireNonNull(eventType, "eventType must not be null");
        Objects.requireNonNull(decisionCode, "decisionCode must not be null");
        Objects.requireNonNull(operation, "operation must not be null");
        Objects.requireNonNull(outcome, "outcome must not be null");

        boolean sourceOperation = operation == ControlPlaneAuditOperation.SOURCE_PUBLICATION;
        if (sourceOperation != SOURCE_OUTCOMES.contains(outcome)) {
            throw new IllegalArgumentException("operation and outcome do not describe the same control-plane flow");
        }
        if (sourceOperation) {
            sourceId = DomainValidation.requiredText("sourceId", sourceId);
            if (!SAFE_DIAGNOSTIC_ID.matcher(sourceId).matches()) {
                throw new IllegalArgumentException("sourceId must use 1 to 256 safe diagnostic characters");
            }
            if (sourceSequence == null || sourceSequence <= 0) {
                throw new IllegalArgumentException("source publication requires a positive sourceSequence");
            }
        } else if (sourceId != null || sourceSequence != null) {
            throw new IllegalArgumentException("startup recovery must not carry source diagnostics");
        }

        boolean hasVersion = configVersion != null;
        boolean hasChecksum = configChecksum != null;
        if (hasVersion != hasChecksum) {
            throw new IllegalArgumentException("configVersion and configChecksum must be present together");
        }
        if (hasVersion) {
            configVersion = DomainValidation.policyVersion(configVersion);
            configChecksum = DomainValidation.sha256Checksum(configChecksum);
        }
        if (revision != null && revision <= 0) {
            throw new IllegalArgumentException("revision must be positive when present");
        }
        validateCommittedMetadata(outcome, hasVersion, revision);
        validateClassification(outcome, eventType, decisionCode);
    }

    /** 成功来源发布需要真实版本、checksum 和 revision；其他结果不得伪造持久化事实。 */
    private static void validateCommittedMetadata(
            ControlPlaneAuditOutcome outcome, boolean hasVersion, Long revision) {
        if (outcome == ControlPlaneAuditOutcome.ACTIVATED || outcome == ControlPlaneAuditOutcome.UNCHANGED) {
            if (!hasVersion || revision == null) {
                throw new IllegalArgumentException("successful publication requires config metadata and revision");
            }
            return;
        }
        if (outcome == ControlPlaneAuditOutcome.RECOVERED) {
            if (hasVersion || revision == null) {
                throw new IllegalArgumentException("recovery records only the revision exposed by its inbound use case");
            }
            return;
        }
        if (revision != null) {
            throw new IllegalArgumentException("non-committed control-plane outcome must not carry revision");
        }
    }

    /** 审计事件类型和决策码由结果唯一决定，避免调用方制造相互矛盾的分类。 */
    private static void validateClassification(
            ControlPlaneAuditOutcome outcome,
            AuditEventType eventType,
            AuditDecisionCode decisionCode) {
        AuditEventType expectedType;
        AuditDecisionCode expectedDecision;
        switch (outcome) {
            case ACTIVATED -> {
                expectedType = AuditEventType.CONFIG_CHANGED;
                expectedDecision = AuditDecisionCode.CONFIG_ACTIVATED;
            }
            case UNCHANGED -> {
                expectedType = AuditEventType.CONFIG_CHANGED;
                expectedDecision = AuditDecisionCode.CONFIG_UNCHANGED;
            }
            case RECOVERED -> {
                expectedType = AuditEventType.CONFIG_CHANGED;
                expectedDecision = AuditDecisionCode.CONFIG_RECOVERED;
            }
            case SOURCE_EMPTY -> {
                expectedType = AuditEventType.CONFIG_REJECTED;
                expectedDecision = AuditDecisionCode.CONFIG_EMPTY;
            }
            case SOURCE_REJECTED, PUBLICATION_REJECTED, RECOVERY_REJECTED -> {
                expectedType = AuditEventType.CONFIG_REJECTED;
                expectedDecision = AuditDecisionCode.CONFIG_REJECTED;
            }
            case SOURCE_UNAVAILABLE, PUBLICATION_FAILED, RECOVERY_FAILED -> {
                expectedType = AuditEventType.DEPENDENCY_FAILURE;
                expectedDecision = AuditDecisionCode.DEPENDENCY_FAILURE;
            }
            default -> throw new IllegalStateException("unhandled control-plane outcome: " + outcome);
        }
        if (eventType != expectedType || decisionCode != expectedDecision) {
            throw new IllegalArgumentException("eventType and decisionCode do not match control-plane outcome");
        }
    }

    /** 输出不包含 sourceId、版本或 checksum 的低风险诊断摘要。 */
    @Override
    public String toString() {
        return "ControlPlaneAuditEvent[eventId=" + eventId + ", occurredAt=" + occurredAt
                + ", eventType=" + eventType + ", decisionCode=" + decisionCode
                + ", operation=" + operation + ", outcome=" + outcome
                + ", sourcePresent=" + (sourceId != null) + ", sourceSequencePresent=" + (sourceSequence != null)
                + ", configMetadataPresent=" + (configVersion != null) + ", revisionPresent=" + (revision != null) + "]";
    }
}
