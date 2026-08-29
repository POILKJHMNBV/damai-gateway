package com.damai.gateway.application.port.out;

/** 持久化层对策略发布原子提交的稳定结果。 */
public enum SnapshotPublicationOutcome {
    /** 历史、LKG 和最高版本水位已经在同一原子提交中更新。 */
    COMMITTED,
    /** 相同 SemVer precedence 与相同 checksum 已存在，本次没有改变持久化状态。 */
    IDEMPOTENT,
    /** 版本水位已被其他发布推进，或同版本对应不同 checksum。 */
    VERSION_CONFLICT
}
