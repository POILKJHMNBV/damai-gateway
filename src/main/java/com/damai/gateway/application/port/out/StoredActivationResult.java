package com.damai.gateway.application.port.out;

import com.damai.gateway.domain.DomainValidation;

import java.time.Instant;

/**
 * 幂等记录中保存的非敏感激活结果摘要，不保存原始候选文档或幂等键。
 *
 * @param outcome 稳定结果分类
 * @param version 可选策略版本，候选不可解析时为空
 * @param checksum 可选策略校验和，候选不可解析时为空
 * @param decisionCode 稳定且低基数的决策码
 * @param completedAt 终态完成时间
 */
public record StoredActivationResult(
        String outcome, String version, String checksum, String decisionCode, Instant completedAt) {

    /** 创建持久化结果摘要并校验可选元数据。 */
    public StoredActivationResult {
        outcome = DomainValidation.requiredText("outcome", outcome);
        version = version == null ? null : DomainValidation.policyVersion(version);
        checksum = checksum == null ? null : DomainValidation.sha256Checksum(checksum);
        decisionCode = DomainValidation.requiredText("decisionCode", decisionCode);
        if (completedAt == null) {
            throw new IllegalArgumentException("completedAt must not be null");
        }
    }
}
