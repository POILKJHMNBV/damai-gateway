package com.damai.gateway.application.port.in.routing;

import com.damai.gateway.domain.DomainValidation;

import java.util.Objects;

/**
 * 外部路由策略回滚命令；只定位可信历史中的精确 version+checksum 快照。
 *
 * <p>命令不携带候选文档或领域包。未来回滚服务必须加载未改写的历史 raw JSON，
 * 重新通过完整校验后才允许激活，并且不得降低版本最高水位。</p>
 *
 * @param targetVersion 目标策略的严格 SemVer 版本
 * @param targetChecksum 目标策略的小写 64 位 SHA-256 校验和
 * @param idempotencyKey 回滚操作的幂等标识，长度 8～128
 */
public record RollbackRoutePolicyCommand(
        String targetVersion,
        String targetChecksum,
        IdempotencyKey idempotencyKey) {

    /** 创建回滚命令并规范化精确快照键。 */
    public RollbackRoutePolicyCommand {
        targetVersion = DomainValidation.policyVersion(targetVersion);
        targetChecksum = DomainValidation.sha256Checksum(targetChecksum);
        Objects.requireNonNull(idempotencyKey, "idempotencyKey must not be null");
    }
}
