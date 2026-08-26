package com.damai.gateway.domain.traffic;

/** 可组合生成分布式限流键的可信流量维度。 */
public enum TrafficDimension {
    /** 稳定路由标识维度。 */
    ROUTE,
    /** 渠道标识维度。 */
    CHANNEL,
    /** 已认证主体维度。 */
    PRINCIPAL,
    /** 可信代理链解析的客户端地址维度。 */
    IP,
    /** 受控设备标识维度。 */
    DEVICE,
    /** 经隐私评审后使用的匿名指纹维度。 */
    ANONYMOUS_FINGERPRINT
}
