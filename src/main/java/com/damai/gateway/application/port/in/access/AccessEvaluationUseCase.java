package com.damai.gateway.application.port.in.access;

import com.damai.gateway.domain.access.AccessDecision;

import java.util.concurrent.CompletionStage;

/**
 * 访问认证与授权组合用例；输出领域决策，不直接暴露 WebFlux 或认证框架对象。
 */
public interface AccessEvaluationUseCase {

    /**
     * 异步完成一次访问判断。
     *
     * @param query 访问事实与路由安全策略
     * @return 带稳定决策码和正确状态码的访问决策
     */
    CompletionStage<AccessDecision> evaluate(AccessEvaluationQuery query);
}
