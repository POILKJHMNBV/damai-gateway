package com.damai.gateway.application.port.in.routing;

import java.util.concurrent.CompletionStage;

/**
 * 路由策略激活入站用例；组合校验与运行时快照端口，但不暴露适配器类型。
 * PUBLISH 使用命令中的 bundle，ROLLBACK 必须按命令中的 version+checksum 从可信历史
 * 快照加载并重新校验，不能信任调用方携带的完整 bundle。
 */
public interface RoutePolicyActivationUseCase {

    /**
     * 异步执行一次幂等激活请求。
     *
     * @param command 激活命令
     * @return 激活结果；外部存储失败以异常完成
     */
    CompletionStage<RoutePolicyActivationResult> activate(ActivateRoutePolicyCommand command);
}
