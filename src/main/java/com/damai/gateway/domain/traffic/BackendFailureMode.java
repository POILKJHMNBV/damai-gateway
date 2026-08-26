package com.damai.gateway.domain.traffic;

/** 分布式限流后端不可用时的明确失败策略。 */
public enum BackendFailureMode {
    /** 后端失败时放行请求，仅适用于风险可接受的非敏感路由。 */
    FAIL_OPEN,
    /** 后端失败时拒绝请求，适用于登录、抢票、支付等敏感路由。 */
    FAIL_CLOSED,
    /** 降级到有界的单实例本地限流器。 */
    LOCAL_FALLBACK
}
