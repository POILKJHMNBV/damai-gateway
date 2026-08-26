package com.damai.gateway.domain.traffic;

/** 无法解析某个限流维度键时的处置方式。 */
public enum MissingKeyAction {
    /** 拒绝请求，防止缺少身份信息时绕过限流。 */
    DENY,
    /** 使用策略定义的受控兜底键。 */
    FALLBACK_KEY
}
