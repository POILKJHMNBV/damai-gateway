package com.damai.gateway.application.service;

import com.damai.gateway.domain.traffic.TrafficDecision;

import java.util.concurrent.CompletionStage;

/**
 * 流量治理组合边界；负责协调限流与并发隔离结果，但不实现具体 Redis 或 Reactor 适配器。
 */
public interface TrafficEvaluationService {

    /**
     * 异步评估一次流量请求。
     *
     * @param query 流量身份和策略
     * @return 带剩余量、重试等待和稳定决策码的结果
     */
    CompletionStage<TrafficDecision> evaluate(TrafficEvaluationQuery query);
}
