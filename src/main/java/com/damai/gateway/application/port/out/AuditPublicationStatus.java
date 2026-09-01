package com.damai.gateway.application.port.out;

/** 审计出口对单次非阻塞接纳尝试的有界结果，不代表 Kafka broker 已持久化。 */
public enum AuditPublicationStatus {
    /** 事件已进入 adapter 的有限发送边界。 */
    ACCEPTED,
    /** 有界发送容量已满，事件未被接纳。 */
    SATURATED,
    /** 外部审计出口当前不可用，事件未被接纳。 */
    UNAVAILABLE
}
