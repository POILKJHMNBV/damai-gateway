package com.damai.gateway.application.port.in.routing;

/**
 * 启动快照恢复的有界判别状态；调用方只能据此观测结果，不能取得持久化原文或可信领域文档。
 */
public enum GatewayRuntimeSnapshotRecoveryStatus {
    /** 已校验并安装一个 revision 更高的持久化快照。 */
    RECOVERED,
    /** 持久化边界没有可恢复快照。 */
    EMPTY,
    /** 持久化快照未通过完整校验或元数据对账。 */
    INVALID,
    /** 快照有效，但其 revision 不高于当前进程内快照。 */
    STALE,
    /** 快照存储读取失败，当前进程内快照保持不变。 */
    STORE_UNAVAILABLE
}
