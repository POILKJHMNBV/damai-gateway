package com.damai.gateway.application.port.out;

import java.util.Optional;

/**
 * 正常发布或显式回滚的不可变原子提交结果。
 *
 * <p>成功提交和幂等命中必须返回存储最终确认的 revisioned active snapshot；冲突不得携带
 * snapshot，避免调用方把未提交候选误当成持久化事实。</p>
 *
 * @param outcome 原子提交结果分类
 * @param activeSnapshot 成功或幂等时的最终活动快照；冲突时必须为空
 */
public record SnapshotCommitResult(
        SnapshotCommitOutcome outcome,
        Optional<RevisionedActiveSnapshot> activeSnapshot) {

    /** 创建提交结果并强制结果分类与活动快照载荷保持一致。 */
    public SnapshotCommitResult {
        if (outcome == null || activeSnapshot == null) {
            throw new IllegalArgumentException("outcome and activeSnapshot must not be null");
        }
        if (outcome == SnapshotCommitOutcome.CONFLICT && activeSnapshot.isPresent()) {
            throw new IllegalArgumentException("conflict result must not carry an active snapshot");
        }
        if (outcome != SnapshotCommitOutcome.CONFLICT && activeSnapshot.isEmpty()) {
            throw new IllegalArgumentException("successful commit result requires an active snapshot");
        }
    }

    /** 创建已改变持久化活动状态的提交结果。 */
    public static SnapshotCommitResult committed(RevisionedActiveSnapshot activeSnapshot) {
        return new SnapshotCommitResult(SnapshotCommitOutcome.COMMITTED, Optional.of(activeSnapshot));
    }

    /** 创建未改变持久化状态且复用既有 revision 的幂等结果。 */
    public static SnapshotCommitResult idempotent(RevisionedActiveSnapshot activeSnapshot) {
        return new SnapshotCommitResult(SnapshotCommitOutcome.IDEMPOTENT, Optional.of(activeSnapshot));
    }

    /** 创建不暴露候选或活动文档的冲突结果。 */
    public static SnapshotCommitResult conflict() {
        return new SnapshotCommitResult(SnapshotCommitOutcome.CONFLICT, Optional.empty());
    }
}
