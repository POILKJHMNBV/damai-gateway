package com.damai.gateway.application.port.out;

/** 策略快照原子提交的稳定结果分类，供正常发布和显式回滚共同使用。 */
public enum SnapshotCommitOutcome {
    /** 原子提交改变了活动状态，并分配了新的持久化 revision。 */
    COMMITTED,
    /** 精确相同的活动状态已经持久化；返回原 revision，不得制造新 revision。 */
    IDEMPOTENT,
    /** 候选与当前持久化状态冲突；不得携带可被误认成已提交候选的活动快照。 */
    CONFLICT
}
