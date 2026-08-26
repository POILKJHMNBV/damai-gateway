package com.damai.gateway.domain.access;

/** 安全策略执行失败时的处置模式。 */
public enum SecurityFailureMode {
    /** 默认拒绝请求，禁止因依赖或解析异常而放行。 */
    DENY
}
