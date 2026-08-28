package com.damai.gateway.application.port.in.routing;

import com.damai.gateway.domain.DomainValidation;
import java.time.Instant;
import java.util.Objects;

/**
 * 路由策略激活结果；不携带底层存储或框架对象。
 *
 * @param outcome 激活结果分类
 * @param version 目标策略包版本
 * @param decisionCode 稳定的应用决策码
 * @param completedAt 操作完成时间
 */
public record RoutePolicyActivationResult(
        ActivationOutcome outcome, String version, String decisionCode, Instant completedAt) {

    /** 创建激活结果并校验完成时间与结果分类的一致性。 */
    public RoutePolicyActivationResult {
        if (outcome == null || completedAt == null) {
            throw new IllegalArgumentException("outcome and completedAt must not be null");
        }
        version = DomainValidation.policyVersion(version);
        decisionCode = required("decisionCode", decisionCode);
    }

    /** 校验结果文本字段，确保审计和管理输出具备稳定语义。 */
    private static String required(String field, String value) {
        Objects.requireNonNull(value, field + " must not be null");
        if (value.isBlank()) {
            throw new IllegalArgumentException(field + " must not be blank");
        }
        return value.trim();
    }
}
