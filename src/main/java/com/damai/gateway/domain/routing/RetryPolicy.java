package com.damai.gateway.domain.routing;

import com.damai.gateway.domain.DomainValidation;
import com.damai.gateway.domain.DomainLimits;

import java.time.Duration;
import java.util.Set;

/**
 * 有界路由重试规则；非幂等请求只有在显式允许且强制幂等键时才可配置。
 *
 * @param maxAttempts 总尝试次数，包含首次调用且至少为 1
 * @param methods 允许重试的 HTTP 方法
 * @param statuses 触发重试的 HTTP 状态码
 * @param exceptions 触发重试的受控异常类型标识
 * @param backoff 重试基础退避时长
 * @param jitter 随机抖动上限，不得超过基础退避
 * @param totalBudget 所有尝试共享的总时间预算
 * @param allowNonIdempotent 是否显式允许非幂等方法重试
 * @param requireIdempotencyKey 是否强制请求携带幂等键
 */
public record RetryPolicy(
        int maxAttempts,
        Set<HttpMethod> methods,
        Set<Integer> statuses,
        Set<String> exceptions,
        Duration backoff,
        Duration jitter,
        Duration totalBudget,
        boolean allowNonIdempotent,
        boolean requireIdempotencyKey) {

    /** 创建重试策略并校验次数、状态码、时限及非幂等安全条件。 */
    public RetryPolicy {
        maxAttempts = DomainValidation.boundedInt(
                "maxAttempts", maxAttempts, 1, DomainLimits.MAX_RETRY_ATTEMPTS);
        methods = DomainValidation.immutableSet("methods", methods);
        statuses = DomainValidation.immutableSet("statuses", statuses);
        if (statuses.stream().anyMatch(status -> status < 100 || status > 599)) {
            throw new IllegalArgumentException("statuses must be HTTP status codes");
        }
        exceptions = DomainValidation.immutableSet("exceptions", exceptions);
        DomainValidation.maximumSize("methods", methods.size(), HttpMethod.values().length - 2);
        DomainValidation.maximumSize("statuses", statuses.size(), 16);
        DomainValidation.maximumSize("exceptions", exceptions.size(), 16);
        backoff = DomainValidation.boundedDuration(
                "backoff", backoff, true, DomainLimits.MAX_RETRY_BACKOFF);
        jitter = DomainValidation.boundedDuration(
                "jitter", jitter, true, DomainLimits.MAX_RETRY_BACKOFF);
        totalBudget = DomainValidation.boundedDuration(
                "totalBudget", totalBudget, false, DomainLimits.MAX_RETRY_TOTAL_BUDGET);
        if (jitter.compareTo(backoff) > 0) {
            throw new IllegalArgumentException("jitter must not exceed backoff");
        }
        // 非幂等重试可能重复下单或支付，必须同时具备路由显式授权和客户端幂等键。
        boolean containsNonIdempotent = methods.stream().anyMatch(method -> switch (method) {
            case POST, PUT, PATCH, DELETE -> true;
            default -> false;
        });
        if (methods.stream().anyMatch(method -> method == HttpMethod.CONNECT || method == HttpMethod.TRACE)) {
            throw new IllegalArgumentException("CONNECT and TRACE are not allowed for retry");
        }
        if (containsNonIdempotent && (!allowNonIdempotent || !requireIdempotencyKey)) {
            throw new IllegalArgumentException(
                    "non-idempotent retry requires allowNonIdempotent and requireIdempotencyKey");
        }
    }

    /**
     * 创建仅允许幂等方法的重试策略。
     *
     * @param maxAttempts 总尝试次数
     * @param methods 允许重试的方法
     * @param statuses 触发重试的状态码
     * @param exceptions 触发重试的异常标识
     * @param backoff 基础退避
     * @param jitter 抖动上限
     * @param totalBudget 总时间预算
     */
    public RetryPolicy(
            int maxAttempts,
            Set<HttpMethod> methods,
            Set<Integer> statuses,
            Set<String> exceptions,
            Duration backoff,
            Duration jitter,
            Duration totalBudget) {
        this(maxAttempts, methods, statuses, exceptions, backoff, jitter, totalBudget, false, false);
    }

    /** 返回不可修改的重试方法集合。 */
    @Override
    public Set<HttpMethod> methods() {
        return Set.copyOf(methods);
    }

    /** 返回不可修改的重试状态码集合。 */
    @Override
    public Set<Integer> statuses() {
        return Set.copyOf(statuses);
    }

    /** 返回不可修改的异常标识集合。 */
    @Override
    public Set<String> exceptions() {
        return Set.copyOf(exceptions);
    }
}
