package com.damai.gateway.domain.routing;

import com.damai.gateway.domain.DomainValidation;
import com.damai.gateway.domain.DomainLimits;

/**
 * 单条路由的超时、熔断、重试和降级规则。
 *
 * @param connectTimeout 下游连接超时
 * @param responseTimeout 下游整体响应超时
 * @param circuitBreaker 熔断器配置
 * @param retry 有界重试配置
 * @param fallback 降级方式
 * @param bulkheadRef 可选并发隔离策略引用
 */
public record ResiliencePolicy(
        java.time.Duration connectTimeout,
        java.time.Duration responseTimeout,
        CircuitBreakerPolicy circuitBreaker,
        RetryPolicy retry,
        FallbackMode fallback,
        String bulkheadRef) {

    /** 创建完整韧性策略，所有核心组件均必须显式提供。 */
    public ResiliencePolicy {
        connectTimeout = DomainValidation.boundedDuration(
                "connectTimeout", connectTimeout, false, DomainLimits.MAX_CONNECT_TIMEOUT);
        responseTimeout = DomainValidation.boundedDuration(
                "responseTimeout", responseTimeout, false, DomainLimits.MAX_RESPONSE_TIMEOUT);
        if (circuitBreaker == null || retry == null || fallback == null) {
            throw new IllegalArgumentException("resilience policy components must not be null");
        }
        bulkheadRef = DomainValidation.optionalText("bulkheadRef", bulkheadRef);
    }
}
