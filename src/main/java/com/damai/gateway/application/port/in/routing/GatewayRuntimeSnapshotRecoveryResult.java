package com.damai.gateway.application.port.in.routing;

import java.util.Optional;

/**
 * 启动快照恢复的安全结果，不暴露 raw JSON、领域对象或持久化实现细节。
 *
 * @param status 有界恢复状态
 * @param recoveredRevision 成功安装的持久化 revision；其他状态为空
 */
public record GatewayRuntimeSnapshotRecoveryResult(
        GatewayRuntimeSnapshotRecoveryStatus status,
        Optional<Long> recoveredRevision) {

    /** 校验判别状态与 revision 的一致性。 */
    public GatewayRuntimeSnapshotRecoveryResult {
        if (status == null || recoveredRevision == null) {
            throw new IllegalArgumentException("recovery result fields must not be null");
        }
        if (status == GatewayRuntimeSnapshotRecoveryStatus.RECOVERED) {
            if (recoveredRevision.isEmpty() || recoveredRevision.orElseThrow() <= 0) {
                throw new IllegalArgumentException("recovered result requires a positive revision");
            }
        } else if (recoveredRevision.isPresent()) {
            throw new IllegalArgumentException("non-recovered result must not carry revision");
        }
    }

    /** 创建成功安装结果。 */
    public static GatewayRuntimeSnapshotRecoveryResult recovered(long revision) {
        return new GatewayRuntimeSnapshotRecoveryResult(
                GatewayRuntimeSnapshotRecoveryStatus.RECOVERED, Optional.of(revision));
    }

    /** 创建不携带内部数据的非安装结果。 */
    public static GatewayRuntimeSnapshotRecoveryResult notRecovered(
            GatewayRuntimeSnapshotRecoveryStatus status) {
        return new GatewayRuntimeSnapshotRecoveryResult(status, Optional.empty());
    }
}
