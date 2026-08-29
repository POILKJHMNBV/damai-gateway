package com.damai.gateway.application.port.in.routing;

import java.util.Objects;

/**
 * 外部路由策略发布命令；只携带尚未受信任的有界原始文档和幂等键。
 *
 * <p>该命令不允许调用方传入领域包或“已验证”标记。未来发布服务必须重新执行
 * schema、语义和 checksum 全量校验后，才能在应用服务包内部创建可信产物。</p>
 *
 * @param candidate 有界但尚未校验的原始 JSON 候选
 * @param idempotencyKey 发布操作的幂等标识，长度 8～128
 */
public record PublishRoutePolicyCommand(RoutePolicyCandidate candidate, IdempotencyKey idempotencyKey) {

    /** 创建发布命令并拒绝缺失的候选文档或幂等键。 */
    public PublishRoutePolicyCommand {
        Objects.requireNonNull(candidate, "candidate must not be null");
        Objects.requireNonNull(idempotencyKey, "idempotencyKey must not be null");
    }
}
