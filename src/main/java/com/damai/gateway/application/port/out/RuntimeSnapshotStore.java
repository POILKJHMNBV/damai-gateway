package com.damai.gateway.application.port.out;

import java.util.Optional;
import java.util.concurrent.CompletionStage;

/**
 * 可信运行时策略快照的纯 Java 异步端口；不定义任何基础设施 adapter。
 *
 * <p>历史查找必须同时匹配版本和 checksum，并返回未被反向序列化改写的原始 JSON。
 * 应用层拿到快照后仍须重新执行 schema、映射、引用、安全语义和 checksum 校验。
 * receipt 容量耗尽时实现必须拒绝或只回收已过期/未被引用的回执，不得删除仍被未过期
 * 幂等完成记录引用的 receipt。</p>
 */
public interface RuntimeSnapshotStore {

    /**
     * 异步加载启动恢复所需的最近有效策略包。
     *
     * @return 带持久化 revision 的最近有效活动快照；不存在或不可恢复时返回 empty
     */
    CompletionStage<Optional<RevisionedActiveSnapshot>> loadLastKnownGood();

    /**
     * 按版本和校验和精确加载历史快照，禁止只按版本命中可能被替换的内容。
     *
     * @param version 目标 SemVer 2.0.0 版本
     * @param checksum 目标小写 64 位 SHA-256
     * @return 版本与校验和均匹配的快照；没有精确匹配时返回 empty
     */
    CompletionStage<Optional<StoredRoutePolicyDocument>> loadHistoricalSnapshot(String version, String checksum);

    /**
     * 原子提交一次正常发布，同时更新有限历史、LKG 和不可降低的最高版本水位。
     *
     * @param reference 与本次原子提交同事务保存回执的不透明引用
     * @param document 已通过完整校验且保留原始 JSON 的策略文档
     * @param maxHistoryEntries 历史保留上限，必须为正
     * @param receiptPolicy commit receipt 的 TTL/容量策略，TTL 不短于幂等完成 TTL
     * @return 原子提交结果；已提交或幂等命中携带存储最终确认的活动快照，冲突不携带快照
     *
     * <p>正常发布和显式回滚必须共享同一条持久化 revision 序列。真正改变活动状态的提交
     * 分配更高 revision；幂等发布返回既有 revision，禁止制造虚假新序号。非冲突结果必须在
     * 同一原子事务内保存 reference 对应的 receipt；冲突不得伪造 receipt。</p>
     */
    CompletionStage<SnapshotCommitResult> commitPublication(
            ActivationCommitReference reference,
            StoredRoutePolicyDocument document,
            int maxHistoryEntries,
            ActivationCommitReceiptPolicy receiptPolicy);

    /**
     * 原子提交显式回滚，只更新 LKG/活动指针，不得降低最高已接受版本水位。
     *
     * @param reference 与本次原子提交同事务保存回执的不透明引用
     * @param document 从 version+checksum 精确历史记录加载并重新校验通过的原始文档
     * @param receiptPolicy commit receipt 的 TTL/容量策略，TTL 不短于幂等完成 TTL
     * @return 原子提交结果；成功或幂等命中携带最终活动快照，冲突不携带快照
     *
     * <p>显式回滚使用与正常发布相同的 revision 序列，不能用 SemVer 高低代替提交顺序。
     * 非冲突结果必须在同一原子事务内保存 reference 对应的 receipt。</p>
     */
    CompletionStage<SnapshotCommitResult> commitRollback(
            ActivationCommitReference reference,
            StoredRoutePolicyDocument document,
            ActivationCommitReceiptPolicy receiptPolicy);

    /**
     * 按不透明引用查询原子提交回执。
     *
     * <p>查询必须以 receipt 为准，不得用当前 active 反推较早操作；即使当前
     * active 已被后续提交推进，仍返回原 outcome、revision、最终文档与 committedAt。</p>
     *
     * @param reference 原提交的不透明引用
     * @return 仍在有界保留期内的原提交回执；不存在或已过期时为 empty
     */
    CompletionStage<Optional<SnapshotCommitReceipt>> loadCommitReceipt(
            ActivationCommitReference reference);

    /** 读取持久化的历史最高已接受 SemVer 水位；不存在时返回 empty。 */
    CompletionStage<Optional<String>> loadHighestAcceptedVersion();

}
