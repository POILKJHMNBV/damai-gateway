package com.damai.gateway.domain.routing;

/** 下游故障或熔断时允许使用的降级方式。 */
public enum FallbackMode {
    /** 不提供降级响应，保留原失败语义。 */
    NONE,
    /** 返回网关生成的标准 Problem Details。 */
    PROBLEM_DETAIL,
    /** 转发到显式批准的内部降级端点。 */
    FORWARD_INTERNAL
}
