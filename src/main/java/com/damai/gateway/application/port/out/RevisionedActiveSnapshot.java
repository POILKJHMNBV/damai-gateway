package com.damai.gateway.application.port.out;

import java.time.Instant;

/**
 * 持久化层确认的活动策略快照；把全局提交顺序与最终活动文档绑定为一个不可分割的值。
 *
 * <p>revision 由真实存储在正常发布和显式回滚之间共享并严格单调分配。该类型只表达端口
 * 契约，不负责生成 revision、持久化文档或切换进程内快照。</p>
 *
 * @param revision 持久化提交序号，必须为正数；幂等提交复用既有序号
 * @param activeDocument 原子提交完成后存储实际确认的最终活动文档
 * @param committedAt 持久化层确认该 revision 的提交时间，幂等命中必须复用原值
 */
public record RevisionedActiveSnapshot(
        long revision,
        StoredRoutePolicyDocument activeDocument,
        Instant committedAt) {

    /** 创建带持久化顺序的活动快照，并拒绝未分配或无文档的状态。 */
    public RevisionedActiveSnapshot {
        if (revision <= 0) {
            throw new IllegalArgumentException("revision must be positive");
        }
        if (activeDocument == null || committedAt == null) {
            throw new IllegalArgumentException("activeDocument and committedAt must not be null");
        }
    }
}
