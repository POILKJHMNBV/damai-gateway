package com.damai.gateway.domain.audit;

/** 审计事件使用的稳定决策码，供监控、检索和告警聚合。 */
public enum AuditDecisionCode {
    /** 请求通过当前治理决策。 */
    ALLOWED,
    /** 路由要求认证但请求未提供有效身份。 */
    AUTH_REQUIRED,
    /** 身份有效但不满足授权要求。 */
    FORBIDDEN,
    /** 渠道签名无效。 */
    INVALID_SIGNATURE,
    /** 检测到 nonce 或请求重放。 */
    REPLAY,
    /** 请求被流量策略拒绝。 */
    RATE_LIMITED,
    /** 路由熔断器处于开启状态。 */
    CIRCUIT_OPEN,
    /** 新配置版本已成功激活。 */
    CONFIG_ACTIVATED,
    /** 候选命中同一已提交配置，活动快照未改变。 */
    CONFIG_UNCHANGED,
    /** 启动恢复安装了更高 revision 的持久化快照。 */
    CONFIG_RECOVERED,
    /** 配置来源为空，旧快照保持不变。 */
    CONFIG_EMPTY,
    /** 新配置版本校验失败并被拒绝。 */
    CONFIG_REJECTED,
    /** 外部依赖不可用或调用失败。 */
    DEPENDENCY_FAILURE
}
