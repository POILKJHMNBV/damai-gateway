package com.damai.gateway.application.service;

import java.util.concurrent.CompletionStage;

/**
 * 路由策略激活服务边界；实际实现负责组合校验与快照端口，但本任务不提供实现类。
 */
public interface RoutePolicyActivationService {

    /**
     * 异步执行一次幂等激活请求。
     *
     * @param command 激活命令
     * @return 激活结果；外部存储失败以异常完成
     */
    CompletionStage<RoutePolicyActivationResult> activate(ActivateRoutePolicyCommand command);
}
