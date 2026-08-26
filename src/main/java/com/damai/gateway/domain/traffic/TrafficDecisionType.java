package com.damai.gateway.domain.traffic;

/** 流量治理执行后的决定类型。 */
public enum TrafficDecisionType {
    /** 正常额度内放行。 */
    ALLOW,
    /** 超限或安全失败而拒绝。 */
    REJECT,
    /** 后端失败后按降级策略放行。 */
    DEGRADED_ALLOW
}
