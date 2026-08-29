package com.damai.gateway.application.port.out;

import com.damai.gateway.domain.DomainValidation;

/**
 * 出站幂等存储使用的有界键值对象；不让外部文本直接成为无约束的持久化键。
 *
 * @param value 去除首尾空白后的调用方键，长度范围 8～128 个字符
 */
public record ActivationIdempotencyKey(String value) {

    /** 校验持久化键边界，防止空键、超长键和日志中出现原文。 */
    public ActivationIdempotencyKey {
        value = DomainValidation.requiredText("idempotencyKey", value);
        if (value.length() < 8 || value.length() > 128) {
            throw new IllegalArgumentException("idempotency key length must be 8..128");
        }
    }

    /** 幂等键可能关联敏感管理操作，诊断文本不得泄露原文。 */
    @Override
    public String toString() {
        return "ActivationIdempotencyKey[REDACTED]";
    }
}
