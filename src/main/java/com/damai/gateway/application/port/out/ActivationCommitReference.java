package com.damai.gateway.application.port.out;

import com.damai.gateway.domain.DomainValidation;

/**
 * 快照提交的不透明查询引用；只用于精确关联同事务提交回执。
 *
 * <p>该值不得编码策略版本、checksum、revision、幂等键或持久化位置；
 * 调用方不得解析它或从中推断提交状态。</p>
 *
 * @param value 调用方生成的不透明值，去除首尾空白后长度为 16～256 个字符
 */
public record ActivationCommitReference(String value) {

    /** 校验查询引用的有界性，防止空值或过长持久化键。 */
    public ActivationCommitReference {
        value = DomainValidation.requiredText("activationCommitReference", value);
        if (value.length() < 16 || value.length() > 256) {
            throw new IllegalArgumentException("activation commit reference length must be 16..256");
        }
    }

    /** 提交引用可关联管理操作，诊断文本不得泄露原值。 */
    @Override
    public String toString() {
        return "ActivationCommitReference[REDACTED]";
    }
}
