package com.damai.gateway.application.port.out;

import com.damai.gateway.domain.DomainValidation;

/**
 * 激活动作精确载荷的 SHA-256 指纹；幂等存储只比较该值，不保存或猜测原始载荷内容。
 *
 * @param value 小写 64 位十六进制 SHA-256 文本
 */
public record ActivationOperationFingerprint(String value) {

    /** 校验指纹传输格式，避免不同调用方用不同文本表示同一幂等绑定。 */
    public ActivationOperationFingerprint {
        value = DomainValidation.sha256Checksum(value);
    }

    /** 指纹属于安全标识，诊断文本不得暴露完整值。 */
    @Override
    public String toString() {
        return "ActivationOperationFingerprint[REDACTED]";
    }
}
