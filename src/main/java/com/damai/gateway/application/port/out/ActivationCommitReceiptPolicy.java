package com.damai.gateway.application.port.out;

import java.time.Duration;
import java.util.Objects;

/**
 * 提交回执的有界保留策略；把回执 TTL 与幂等完成 TTL 的覆盖关系固化在端口值中。
 *
 * @param receiptTtl commit receipt 保留时间，必须为有限正值且不得短于幂等完成 TTL
 * @param idempotencyCompletedTtl 对应激活幂等完成记录的 TTL，必须为有限正值
 * @param maxEntries receipt 最大条目数，范围 1～100000
 */
public record ActivationCommitReceiptPolicy(
        Duration receiptTtl,
        Duration idempotencyCompletedTtl,
        int maxEntries) {

    /** receipt TTL 硬上限，避免配置成近似永久的持久状态。 */
    public static final Duration MAX_RECEIPT_TTL = Duration.ofDays(30);
    /** receipt 条目数硬上限。 */
    public static final int MAX_ENTRIES = 100_000;

    /** 校验 TTL 覆盖关系和容量上限，不允许无界回执状态。 */
    public ActivationCommitReceiptPolicy {
        requirePositive("receiptTtl", receiptTtl);
        requirePositive("idempotencyCompletedTtl", idempotencyCompletedTtl);
        if (receiptTtl.compareTo(idempotencyCompletedTtl) < 0) {
            throw new IllegalArgumentException("receiptTtl must not be shorter than idempotencyCompletedTtl");
        }
        if (receiptTtl.compareTo(MAX_RECEIPT_TTL) > 0) {
            throw new IllegalArgumentException("receiptTtl must not exceed " + MAX_RECEIPT_TTL);
        }
        if (maxEntries < 1 || maxEntries > MAX_ENTRIES) {
            throw new IllegalArgumentException("maxEntries must be between 1 and " + MAX_ENTRIES);
        }
    }

    /** 拒绝 null、零值或负值 TTL，保证保留策略可执行。 */
    private static void requirePositive(String field, Duration value) {
        Objects.requireNonNull(value, field + " must not be null");
        if (value.isZero() || value.isNegative()) {
            throw new IllegalArgumentException(field + " must be positive");
        }
    }
}
