package com.damai.gateway.application.port.out;

import com.damai.gateway.domain.traffic.TrafficDecision;
import com.damai.gateway.domain.traffic.TrafficIdentity;
import com.damai.gateway.domain.traffic.TrafficPolicy;

import java.util.concurrent.CompletionStage;

/**
 * 分布式流量判断端口；策略和可信流量身份均由应用层传入，后端细节留在基础设施。
 */
public interface RateLimitEngine {

    /**
     * 异步执行一次组合限流判断。
     *
     * @param identity 已完成信任边界处理的流量身份
     * @param policy 当前生效的限流策略
     * @return 带稳定决策码和剩余量的流量决策
     */
    CompletionStage<TrafficDecision> evaluate(TrafficIdentity identity, TrafficPolicy policy);
}
