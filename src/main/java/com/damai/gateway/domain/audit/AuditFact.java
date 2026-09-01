package com.damai.gateway.domain.audit;

import java.time.Instant;

/**
 * 网关可发布审计事实的判别式公共边界。
 *
 * <p>请求态事实与控制面事实拥有不同的必填字段和安全约束，调用方只能按具体类型构造，
 * 不得通过放宽请求态字段来伪造配置生命周期事件。</p>
 */
public sealed interface AuditFact permits GatewayAuditEvent, ControlPlaneAuditEvent {

    /** @return 审计事实的有界唯一标识 */
    String eventId();

    /** @return 事实发生时间 */
    Instant occurredAt();

    /** @return 稳定事件分类 */
    AuditEventType eventType();

    /** @return 稳定决策分类 */
    AuditDecisionCode decisionCode();
}
