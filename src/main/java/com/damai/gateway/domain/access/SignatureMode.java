package com.damai.gateway.domain.access;

/** 路由对渠道签名的要求级别。 */
public enum SignatureMode {
    /** 不要求渠道签名。 */
    NONE,
    /** 存在签名时校验，不存在时仍可继续后续策略。 */
    OPTIONAL,
    /** 必须提供并通过签名校验。 */
    REQUIRED
}
