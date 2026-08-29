package com.damai.gateway.domain.traffic;

import com.damai.gateway.domain.DomainValidation;

import java.time.Duration;

/**
 * 流量治理结果，统一携带策略、剩余额度、重试等待时间和稳定决策码。
 *
 * @param decision 决定类型
 * @param policyId 产生决定的策略标识
 * @param remaining 决策后的剩余额度，不得为负
 * @param retryAfter 拒绝请求时的重试等待时长；放行时必须为空
 * @param decisionCode 用于错误响应、指标与审计的稳定决策码
 */
public record TrafficDecision(
        TrafficDecisionType decision,
        String policyId,
        long remaining,
        Duration retryAfter,
        String decisionCode) {

    /** 创建流量决定并校验允许/拒绝与重试提示的一致性。 */
    public TrafficDecision {
        if (decision == null) {
            throw new IllegalArgumentException("decision must not be null");
        }
        policyId = DomainValidation.requiredText("policyId", policyId);
        if (remaining < 0) {
            throw new IllegalArgumentException("remaining must be non-negative");
        }
        if (retryAfter != null) {
            retryAfter = DomainValidation.duration("retryAfter", retryAfter, false);
        }
        decisionCode = DomainValidation.requiredText("decisionCode", decisionCode);
        // Retry-After 只描述拒绝后的恢复时间，正常放行时携带会误导客户端。
        if (decision != TrafficDecisionType.REJECT && retryAfter != null) {
            throw new IllegalArgumentException("only reject decisions may carry retryAfter");
        }
        if (decision == TrafficDecisionType.REJECT && retryAfter == null) {
            throw new IllegalArgumentException("reject decision requires retryAfter");
        }
    }
}
