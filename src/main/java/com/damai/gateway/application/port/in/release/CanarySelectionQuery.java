package com.damai.gateway.application.port.in.release;

import com.damai.gateway.domain.release.CanaryPolicy;
import com.damai.gateway.domain.traffic.TrafficIdentity;

/**
 * 灰度选择查询；稳定身份从应用边界显式传入，不使用线程局部请求状态。
 *
 * @param identity 已完成信任处理的流量身份
 * @param policy 当前灰度策略
 */
public record CanarySelectionQuery(TrafficIdentity identity, CanaryPolicy policy) {

    /** 拒绝缺少身份或灰度策略的查询。 */
    public CanarySelectionQuery {
        if (identity == null || policy == null) {
            throw new IllegalArgumentException("identity and policy must not be null");
        }
    }
}
