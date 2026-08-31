package com.damai.gateway.application.port.in.routing;

import java.util.concurrent.CompletionStage;

/**
 * 从持久化最近有效快照恢复 application 运行时读模型的入站用例。
 *
 * <p>实现必须重新执行完整校验，并且只安装 revision 更高的快照；任何失败均不得清空或
 * 降级当前快照，也不得触发发布、回滚、receipt 或幂等写操作。</p>
 */
public interface GatewayRuntimeSnapshotRecoveryUseCase {

    /**
     * 异步尝试恢复当前运行时快照。
     *
     * @return 有界恢复结果，不携带持久化原文或可信领域文档
     */
    CompletionStage<GatewayRuntimeSnapshotRecoveryResult> recoverLastKnownGood();
}
