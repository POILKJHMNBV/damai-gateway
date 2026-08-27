package com.damai.gateway.application.port.out;

import com.damai.gateway.domain.routing.RoutePolicyBundle;

import java.util.Optional;
import java.util.concurrent.CompletionStage;

/**
 * 最近有效策略快照的持久化端口；存取边界保持异步且不携带基础设施类型。
 */
public interface RuntimeSnapshotStore {

    /**
     * 异步加载启动恢复所需的最近有效策略包。
     *
     * @return 最近有效策略包；不存在或不可恢复时返回 empty
     */
    CompletionStage<Optional<RoutePolicyBundle>> loadLastKnownGood();

    /**
     * 异步保存已完成校验的策略包。
     *
     * @param bundle 必须是完整且不可变的策略包
     * @return 保存完成信号；失败通过异常完成
     */
    CompletionStage<Void> saveLastKnownGood(RoutePolicyBundle bundle);
}
