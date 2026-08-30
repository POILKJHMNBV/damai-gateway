package com.damai.gateway.application.model;

import com.damai.gateway.domain.routing.RoutePolicyBundle;

import java.time.Instant;
import java.util.Objects;

/**
 * 进程内使用的不可变路由策略读模型；它把已校验策略、持久化顺序和提交时间绑定在一起。
 *
 * <p>该模型不属于领域聚合，也不负责生成 revision 或决定是否替换当前快照。version 和
 * checksum 始终来自绑定的完整校验 bundle，revision 与 committedAt 必须来自持久化提交事实。</p>
 *
 * @param bundle 已完成 schema、语义和 checksum 校验的策略包
 * @param revision 持久化提交序号，必须为正数
 * @param committedAt 持久化提交确认时间，不允许由请求时间替代
 */
public record GatewayRuntimeSnapshot(RoutePolicyBundle bundle, long revision, Instant committedAt) {

    /** 创建不可变运行时快照，并确保顺序和提交时间存在。 */
    public GatewayRuntimeSnapshot {
        Objects.requireNonNull(bundle, "bundle must not be null");
        if (revision <= 0) {
            throw new IllegalArgumentException("revision must be positive");
        }
        Objects.requireNonNull(committedAt, "committedAt must not be null");
    }

    /** 返回快照所绑定的安全版本摘要。 */
    public String version() {
        return bundle.version();
    }

    /** 返回快照所绑定的安全 checksum 摘要。 */
    public String checksum() {
        return bundle.checksum();
    }
}
