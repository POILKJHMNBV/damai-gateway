package com.damai.gateway.domain.audit;

/** 网关需要异步发布的安全与治理审计事件类型。 */
public enum AuditEventType {
    /** 身份认证失败。 */
    AUTHENTICATION_FAILED,
    /** 权限校验失败。 */
    AUTHORIZATION_FAILED,
    /** 渠道签名校验失败。 */
    SIGNATURE_FAILED,
    /** 检测到重复请求。 */
    REPLAY_DETECTED,
    /** 请求命中限流。 */
    RATE_LIMITED,
    /** 下游路由熔断器开启。 */
    CIRCUIT_OPEN,
    /** 路由或策略配置成功变更。 */
    CONFIG_CHANGED,
    /** 路由或策略配置被拒绝。 */
    CONFIG_REJECTED,
    /** 配置来源、发布出口或恢复存储不可用。 */
    DEPENDENCY_FAILURE,
    /** 渠道凭证完成轮换。 */
    CREDENTIAL_ROTATED,
    /** 渠道凭证被吊销。 */
    CREDENTIAL_REVOKED,
    /** 请求因其他安全或治理规则被拒绝。 */
    REQUEST_REJECTED
}
