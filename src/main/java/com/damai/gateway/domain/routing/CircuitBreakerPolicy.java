package com.damai.gateway.domain.routing;

import com.damai.gateway.domain.DomainValidation;
import com.damai.gateway.domain.DomainLimits;

import java.time.Duration;

/**
 * 单条路由的熔断器阈值配置。
 *
 * @param slidingWindow 统计滑动窗口大小，必须大于零
 * @param failureThresholdBasisPoints 失败率阈值，单位为基点，范围 0～10000
 * @param slowCallThreshold 慢调用判定时长
 * @param openDuration 熔断器保持开启的时长
 */
public record CircuitBreakerPolicy(
        int slidingWindow,
        int failureThresholdBasisPoints,
        Duration slowCallThreshold,
        Duration openDuration) {

    /** 创建熔断策略并校验窗口、失败率及时间范围。 */
    public CircuitBreakerPolicy {
        slidingWindow = DomainValidation.boundedInt(
                "slidingWindow", slidingWindow, 1, DomainLimits.MAX_CIRCUIT_SLIDING_WINDOW);
        if (failureThresholdBasisPoints < 0 || failureThresholdBasisPoints > 10_000) {
            throw new IllegalArgumentException("failureThresholdBasisPoints must be 0..10000");
        }
        slowCallThreshold = DomainValidation.boundedDuration(
                "slowCallThreshold", slowCallThreshold, false, DomainLimits.MAX_RESPONSE_TIMEOUT);
        openDuration = DomainValidation.boundedDuration(
                "openDuration", openDuration, false, DomainLimits.MAX_RESPONSE_TIMEOUT);
    }
}
