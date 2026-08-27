package com.damai.gateway.application.port.in.release;

/**
 * 灰度目标选择用例；适配器负责把结果写入网关上下文，选择逻辑保持在应用编排层。
 */
public interface CanarySelectionUseCase {

    /**
     * 根据白名单和稳定分桶规则选择发布目标。
     *
     * @param query 灰度身份和策略
     * @return 目标及稳定决策码
     */
    CanarySelectionResult select(CanarySelectionQuery query);
}
