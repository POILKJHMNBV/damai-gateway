package com.damai.gateway.domain.traffic;

import com.damai.gateway.domain.DomainValidation;
import com.damai.gateway.domain.DomainLimits;

/**
 * 令牌桶参数，补充速率按每秒令牌数表示，请求成本按每次请求令牌数表示。
 *
 * @param replenishRate 每秒补充令牌数，必须为有限正数
 * @param burstCapacity 桶最大容量
 * @param requestedTokens 单次请求消耗令牌数，不得超过桶容量
 */
public record TokenBucket(double replenishRate, long burstCapacity, long requestedTokens) {

    /** 创建令牌桶并校验速率、容量和单次消耗范围。 */
    public TokenBucket {
        if (!Double.isFinite(replenishRate) || replenishRate <= 0
                || replenishRate > DomainLimits.MAX_TOKEN_REPLENISH_RATE) {
            throw new IllegalArgumentException("replenishRate must be finite, positive and within the hard limit");
        }
        burstCapacity = DomainValidation.boundedLong(
                "burstCapacity", burstCapacity, 1, DomainLimits.MAX_TOKEN_OR_QUOTA);
        requestedTokens = DomainValidation.boundedLong(
                "requestedTokens", requestedTokens, 1, DomainLimits.MAX_TOKEN_OR_QUOTA);
        // 单次成本超过桶容量会导致请求永远无法通过，因此在配置发布前拒绝。
        if (requestedTokens > burstCapacity) {
            throw new IllegalArgumentException("requestedTokens must not exceed burstCapacity");
        }
    }
}
