package com.damai.gateway.application.port.out;

import java.time.Duration;
import java.util.Objects;

/**
 * 激活幂等状态的有限资源策略；同时约束处理中租约、完成记录 TTL 和最大条目数。
 *
 * @param inProgressLease 处理中 claim 的租约，正数且不超过 1 小时
 * @param completedTtl 已完成结果的保留时间，正数且不超过 7 天
 * @param maxEntries 幂等记录最大条目数，范围 1～100000
 */
public record ActivationIdempotencyPolicy(
        Duration inProgressLease, Duration completedTtl, int maxEntries) {

    /** 处理中租约的硬上限，防止故障 claim 永久占用。 */
    public static final Duration MAX_IN_PROGRESS_LEASE = Duration.ofHours(1);
    /** 完成记录 TTL 的硬上限，防止幂等状态无界保留。 */
    public static final Duration MAX_COMPLETED_TTL = Duration.ofDays(7);
    /** 单实例幂等记录条目硬上限。 */
    public static final int MAX_ENTRIES = 100_000;

    /** 校验每个有界资源参数，拒绝零值、负值和不可接受的大值。 */
    public ActivationIdempotencyPolicy {
        requireBoundedPositive("inProgressLease", inProgressLease, MAX_IN_PROGRESS_LEASE);
        requireBoundedPositive("completedTtl", completedTtl, MAX_COMPLETED_TTL);
        if (maxEntries < 1 || maxEntries > MAX_ENTRIES) {
            throw new IllegalArgumentException("maxEntries must be between 1 and " + MAX_ENTRIES);
        }
    }

    /** 统一校验有限正持续时间。 */
    private static void requireBoundedPositive(String field, Duration value, Duration maximum) {
        Objects.requireNonNull(value, field + " must not be null");
        if (value.isZero() || value.isNegative() || value.compareTo(maximum) > 0) {
            throw new IllegalArgumentException(field + " must be positive and no greater than " + maximum);
        }
    }
}
