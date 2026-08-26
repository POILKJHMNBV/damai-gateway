package com.damai.gateway.domain.release;

/** 灰度稳定分桶可选择的身份键，按策略配置的优先级依次尝试。 */
public enum CanaryHashKey {
    /** 已认证主体标识。 */
    SUBJECT,
    /** 受控设备标识。 */
    DEVICE,
    /** 渠道标识。 */
    CHANNEL,
    /** 可信代理链解析的客户端地址。 */
    IP
}
