package com.damai.gateway.domain.access;

import com.damai.gateway.domain.DomainValidation;

/**
 * 由外部密钥系统管理的秘密引用；领域层仅持有定位句柄，不持有秘密明文。
 *
 * @param value 非空的秘密引用标识
 */
public record SecretReference(String value) {

    /** 创建并规范化秘密引用。 */
    public SecretReference {
        value = DomainValidation.requiredText("secret reference", value);
    }

    /** 返回固定脱敏文本，防止引用位置随对象日志泄露。 */
    @Override
    public String toString() {
        return "SecretReference[[REDACTED]]";
    }
}
