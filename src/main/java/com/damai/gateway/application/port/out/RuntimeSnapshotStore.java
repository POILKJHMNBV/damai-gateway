package com.damai.gateway.application.port.out;

import com.damai.gateway.domain.routing.RoutePolicyBundle;

import java.util.Optional;
import java.util.concurrent.CompletionStage;

/**
 * 可信运行时策略快照的纯 Java 异步端口；不定义任何基础设施 adapter。
 *
 * <p>历史查找必须同时匹配版本和 checksum。应用层拿到回滚快照后仍须重新执行
 * schema、引用、安全语义和 checksum 校验；端口本身不能把持久化结果当作永远可信。</p>
 */
public interface RuntimeSnapshotStore {

    /**
     * 异步加载启动恢复所需的最近有效策略包。
     *
     * @return 最近有效策略包；不存在或不可恢复时返回 empty
     */
    CompletionStage<Optional<RoutePolicyBundle>> loadLastKnownGood();

    /**
     * 按版本和校验和精确加载历史快照，禁止只按版本命中可能被替换的内容。
     *
     * @param version 目标 SemVer 2.0.0 版本
     * @param checksum 目标小写 64 位 SHA-256
     * @return 版本与校验和均匹配的快照；没有精确匹配时返回 empty
     */
    CompletionStage<Optional<RoutePolicyBundle>> loadHistoricalSnapshot(String version, String checksum);

    /**
     * 异步保存已完成校验的策略包。
     *
     * @param bundle 必须是完整且不可变的策略包
     * @return 保存完成信号；失败通过异常完成
     */
    CompletionStage<Void> saveLastKnownGood(RoutePolicyBundle bundle);

    /**
     * 保存有限数量的历史快照，并由 adapter 原子淘汰超出上限的旧项。
     *
     * @param bundle 已完成校验的策略包
     * @param maxHistoryEntries 历史保留上限，必须为正且不能解释为无限
     * @return 保存完成信号；失败通过异常完成
     */
    CompletionStage<Void> saveHistoricalSnapshot(RoutePolicyBundle bundle, int maxHistoryEntries);

    /** 读取持久化的历史最高已接受 SemVer 水位；不存在时返回 empty。 */
    CompletionStage<Optional<String>> loadHighestAcceptedVersion();

    /**
     * 保存历史最高版本水位；实现必须原子拒绝低于现有水位的写入，防止回滚降低发布门槛。
     *
     * @param version 新的 SemVer 2.0.0 水位
     * @return 保存完成信号；低版本或非法版本通过异常完成
     */
    CompletionStage<Void> saveHighestAcceptedVersion(String version);
}
