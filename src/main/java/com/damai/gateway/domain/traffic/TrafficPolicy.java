package com.damai.gateway.domain.traffic;

import com.damai.gateway.domain.DomainValidation;
import com.damai.gateway.domain.DomainLimits;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 可组合的不可变分布式限流与本地并发隔离策略。
 *
 * @param policyId 稳定策略标识
 * @param dimensions 按顺序参与限流键生成的唯一维度列表
 * @param tokenBucket 令牌桶限制
 * @param quotas 可叠加的时间窗口配额
 * @param missingKeyAction 缺少维度键时的处置方式
 * @param backendFailureMode 限流后端失败时的处置方式
 * @param localConcurrency 单实例并发隔离参数
 * @param denyStatus 拒绝时使用的 HTTP 错误状态，默认 429
 */
public record TrafficPolicy(
        String policyId,
        List<TrafficDimension> dimensions,
        TokenBucket tokenBucket,
        List<QuotaWindow> quotas,
        MissingKeyAction missingKeyAction,
        BackendFailureMode backendFailureMode,
        LocalConcurrencyPolicy localConcurrency,
        int denyStatus) {

    /** 创建流量策略并校验维度顺序、组件完整性和拒绝状态。 */
    public TrafficPolicy {
        policyId = DomainValidation.requiredText("policyId", policyId);
        dimensions = DomainValidation.immutableList("dimensions", dimensions);
        if (dimensions.isEmpty() || dimensions.stream().anyMatch(dimension -> dimension == null)) {
            throw new IllegalArgumentException("dimensions must not be empty or contain null");
        }
        // 重复维度会生成含义不明确的限流键，并破坏跨实例的一致性。
        if (new HashSet<>(dimensions).size() != dimensions.size()) {
            throw new IllegalArgumentException("dimensions must be ordered and unique");
        }
        if (tokenBucket == null || missingKeyAction == null || backendFailureMode == null || localConcurrency == null) {
            throw new IllegalArgumentException("traffic policy components must not be null");
        }
        quotas = DomainValidation.immutableList("quotas", quotas);
        DomainValidation.maximumSize("quotas", quotas.size(), DomainLimits.MAX_QUOTA_WINDOWS);
        denyStatus = DomainValidation.statusCode("denyStatus", denyStatus);
        if (denyStatus < 400) {
            throw new IllegalArgumentException("denyStatus must be an error status");
        }
    }

    /**
     * 创建默认使用 429 状态码的流量策略。
     *
     * @param policyId 策略标识
     * @param dimensions 有序限流维度
     * @param tokenBucket 令牌桶参数
     * @param quotas 时间窗口配额
     * @param missingKeyAction 缺键处置方式
     * @param backendFailureMode 后端失败模式
     * @param localConcurrency 本地并发策略
     */
    public TrafficPolicy(
            String policyId,
            List<TrafficDimension> dimensions,
            TokenBucket tokenBucket,
            List<QuotaWindow> quotas,
            MissingKeyAction missingKeyAction,
            BackendFailureMode backendFailureMode,
            LocalConcurrencyPolicy localConcurrency) {
        this(policyId, dimensions, tokenBucket, quotas, missingKeyAction, backendFailureMode, localConcurrency, 429);
    }

    /** 返回保持配置顺序的不可修改维度列表。 */
    @Override
    public List<TrafficDimension> dimensions() {
        return List.copyOf(dimensions);
    }

    /** 返回不可修改的配额窗口列表。 */
    @Override
    public List<QuotaWindow> quotas() {
        return List.copyOf(quotas);
    }
}
