package com.damai.gateway.application.port.in.routing;

import java.util.concurrent.CompletionStage;

/**
 * 路由策略发布入站端口；公开边界只接收不受信任的原始候选或精确回滚键。
 *
 * <p>本接口只定义后续发布阶段的契约，不包含激活、持久化、幂等、水位或 Nacos 实现。</p>
 */
public interface RoutePolicyPublicationUseCase {

    /**
     * 异步发布原始策略候选。
     *
     * @param command 原始候选与幂等键
     * @return 发布结果；外部存储失败以异常完成
     */
    CompletionStage<RoutePolicyActivationResult> publish(PublishRoutePolicyCommand command);

    /**
     * 异步回滚到精确历史快照。
     *
     * @param command 目标版本、校验和与幂等键
     * @return 回滚结果；外部存储失败以异常完成
     */
    CompletionStage<RoutePolicyActivationResult> rollback(RollbackRoutePolicyCommand command);
}
