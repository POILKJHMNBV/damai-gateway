package com.damai.gateway.application.port.in.routing;

import java.util.concurrent.CompletionStage;

/**
 * 路由策略激活入站用例；组合校验、幂等与运行时快照端口，但不暴露适配器类型。
 * PUBLISH 只能接收校验用例签发的可信文档；ROLLBACK 必须按 version+checksum 加载保存的
 * 原始 JSON 并重新校验，任何外部调用方都不能直接注入领域 bundle。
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
