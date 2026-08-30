package com.damai.gateway.application.port.out;

import java.time.Instant;

/**
 * 快照原子提交的不可变持久化回执；在 active 被后续操作推进后仍表达原提交事实。
 *
 * <p>回执与快照变更必须在同一持久化事务中写入。冲突没有提交事实，
 * 因此不得伪造 receipt。</p>
 *
 * @param reference 精确查找本回执的不透明引用
 * @param outcome 原子提交的原始结果，只能是 COMMITTED 或 IDEMPOTENT
 * @param revision 原提交最终活动文档的持久化正整数 revision
 * @param finalDocument 原提交后存储确认的最终活动文档
 * @param committedAt 由持久化提交事实产生的时间，应用层不得补造
 */
public record SnapshotCommitReceipt(
        ActivationCommitReference reference,
        SnapshotCommitOutcome outcome,
        long revision,
        StoredRoutePolicyDocument finalDocument,
        Instant committedAt) {

    /** 创建可恢复的提交回执，并拒绝冲突、无序号或缺失文档/时间的状态。 */
    public SnapshotCommitReceipt {
        if (reference == null || outcome == null || finalDocument == null || committedAt == null) {
            throw new IllegalArgumentException("reference, outcome, finalDocument and committedAt must not be null");
        }
        if (outcome == SnapshotCommitOutcome.CONFLICT) {
            throw new IllegalArgumentException("conflict must not create a commit receipt");
        }
        if (revision <= 0) {
            throw new IllegalArgumentException("revision must be positive");
        }
    }

    /** 回执诊断文本隐藏 reference 和策略文档，只保留非敏感提交元数据。 */
    @Override
    public String toString() {
        return "SnapshotCommitReceipt[reference=[REDACTED], outcome=" + outcome
                + ", revision=" + revision + ", finalDocument=[REDACTED], committedAt=" + committedAt + "]";
    }
}
