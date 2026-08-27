package com.damai.gateway.application.service;

/**
 * 灰度目标选择边界；选择逻辑可同步执行，后续适配器只负责将结果写入网关上下文。
 */
public interface CanarySelectionService {

    /**
     * 根据白名单和稳定分桶规则选择发布目标。
     *
     * @param query 灰度身份和策略
     * @return 目标及稳定决策码
     */
    CanarySelectionResult select(CanarySelectionQuery query);
}
