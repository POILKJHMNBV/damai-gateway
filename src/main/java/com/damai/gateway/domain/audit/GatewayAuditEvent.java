package com.damai.gateway.domain.audit;

import com.damai.gateway.domain.DomainValidation;

import java.time.Instant;
import java.util.Map;

/**
 * 可异步发布的版本化审计事实；只允许哈希标识和已脱敏属性进入事件。
 *
 * @param eventId 审计事件唯一标识
 * @param occurredAt 事件发生时间
 * @param traceId 分布式追踪标识
 * @param requestId 网关请求标识
 * @param routeId 稳定路由标识
 * @param eventType 审计事件类型
 * @param decisionCode 稳定决策码
 * @param subjectHash 可选主体 HMAC 伪名，禁止使用主体明文
 * @param clientIpHash 可选客户端地址 HMAC 伪名，禁止使用地址明文
 * @param channelId 可选渠道标识
 * @param status 最终 HTTP 状态码，范围 100～599
 * @param latencyMs 处理耗时，单位毫秒且不得为负
 * @param policyVersion 本次请求固定使用的策略版本
 * @param safeAttributes 允许发布的附加属性
 */
public record GatewayAuditEvent(
        String eventId,
        Instant occurredAt,
        String traceId,
        String requestId,
        String routeId,
        AuditEventType eventType,
        AuditDecisionCode decisionCode,
        PseudonymousIdentifier subjectHash,
        PseudonymousIdentifier clientIpHash,
        String channelId,
        int status,
        long latencyMs,
        String policyVersion,
        Map<String, String> safeAttributes) implements AuditFact {

    /** 审计事件允许跨进程发布的低基数分类属性键。 */
    private static final java.util.Set<String> SAFE_ATTRIBUTE_KEYS = java.util.Set.of(
            "configVersion",
            "credentialVersion",
            "dependency",
            "failureMode",
            "operation",
            "policyId",
            "rateLimitMode",
            "reasonCategory",
            "source",
            "target");

    /** 创建审计事件并在领域边界完成字段校验、属性脱敏与防御复制。 */
    public GatewayAuditEvent {
        eventId = DomainValidation.requiredText("eventId", eventId);
        if (occurredAt == null) {
            throw new IllegalArgumentException("occurredAt must not be null");
        }
        traceId = DomainValidation.requiredText("traceId", traceId);
        requestId = DomainValidation.requiredText("requestId", requestId);
        routeId = DomainValidation.requiredText("routeId", routeId);
        if (eventType == null || decisionCode == null) {
            throw new IllegalArgumentException("eventType and decisionCode must not be null");
        }
        channelId = DomainValidation.optionalText("channelId", channelId);
        status = DomainValidation.statusCode("status", status);
        if (latencyMs < 0) {
            throw new IllegalArgumentException("latencyMs must be non-negative");
        }
        policyVersion = DomainValidation.requiredText("policyVersion", policyVersion);
        // 审计消息可能离开当前进程，未知属性必须在领域边界直接拒绝。
        safeAttributes = DomainValidation.validatedSafeAttributes(
                "safeAttributes", safeAttributes, SAFE_ATTRIBUTE_KEYS);
    }

    /** 输出审计摘要，仅展示安全字段和附加属性数量。 */
    @Override
    public String toString() {
        return "GatewayAuditEvent[eventId=" + eventId + ", occurredAt=" + occurredAt + ", traceId=" + traceId
                + ", requestId=" + requestId + ", routeId=" + routeId + ", eventType=" + eventType
                + ", decisionCode=" + decisionCode + ", subjectHashPresent=" + (subjectHash != null)
                + ", clientIpHashPresent=" + (clientIpHash != null) + ", channelPresent=" + (channelId != null)
                + ", status=" + status + ", latencyMs=" + latencyMs
                + ", policyVersion=" + policyVersion + ", safeAttributeCount=" + safeAttributes.size() + "]";
    }

    /** 返回不可修改的安全附加属性副本。 */
    @Override
    public Map<String, String> safeAttributes() {
        return Map.copyOf(safeAttributes);
    }
}
