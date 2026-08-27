package com.damai.gateway.application.port.in.traffic;

import com.damai.gateway.domain.traffic.TrafficIdentity;
import com.damai.gateway.domain.traffic.TrafficPolicy;

/**
 * 流量判断查询；只接收可信身份与不可变策略，不让用例读取请求线程状态。
 *
 * @param identity 信任边界处理后的流量身份
 * @param policy 当前路由的流量策略
 */
public record TrafficEvaluationQuery(TrafficIdentity identity, TrafficPolicy policy) {

    /** 拒绝缺少流量身份或策略的查询。 */
    public TrafficEvaluationQuery {
        if (identity == null || policy == null) {
            throw new IllegalArgumentException("identity and policy must not be null");
        }
    }
}
