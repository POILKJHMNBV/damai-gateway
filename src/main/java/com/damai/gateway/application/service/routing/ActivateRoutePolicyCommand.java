package com.damai.gateway.application.service.routing;

import com.damai.gateway.application.port.in.routing.IdempotencyKey;
import com.damai.gateway.domain.DomainValidation;

/**
 * 路由策略激活命令；要求幂等标识，便于后续实现安全处理重复刷新请求。
 *
 * @param mode 发布或显式回滚动作
 * @param validatedDocument PUBLISH 携带的校验器签发文档；ROLLBACK 必须为空
 * @param targetVersion ROLLBACK 的目标版本；PUBLISH 必须为空
 * @param targetChecksum ROLLBACK 的目标校验和；PUBLISH 必须为空
 * @param idempotencyKey 本次激活操作的幂等标识
 */
record ActivateRoutePolicyCommand(
        PolicyActivationMode mode,
        ValidatedRoutePolicyDocument validatedDocument,
        String targetVersion,
        String targetChecksum,
        IdempotencyKey idempotencyKey) {

    /** 创建激活命令并强制 PUBLISH/ROLLBACK 两种互斥载荷形状。 */
    ActivateRoutePolicyCommand {
        if (mode == null || idempotencyKey == null) {
            throw new IllegalArgumentException("mode and idempotencyKey must not be null");
        }
        if (mode == PolicyActivationMode.PUBLISH) {
            if (validatedDocument == null || targetVersion != null || targetChecksum != null) {
                throw new IllegalArgumentException("PUBLISH requires validated document and forbids rollback target");
            }
        } else {
            if (validatedDocument != null || targetVersion == null || targetChecksum == null) {
                throw new IllegalArgumentException("ROLLBACK requires version/checksum and forbids validated document");
            }
            targetVersion = DomainValidation.policyVersion(targetVersion);
            targetChecksum = DomainValidation.sha256Checksum(targetChecksum);
        }
    }

    /**
     * 以文本形式创建激活命令，长度校验集中在幂等标识值对象。
     *
     * @param validatedDocument 完整校验器签发的策略文档
     * @param idempotencyKey 幂等标识文本
     */
    ActivateRoutePolicyCommand(ValidatedRoutePolicyDocument validatedDocument, String idempotencyKey) {
        this(PolicyActivationMode.PUBLISH, validatedDocument, null, null, new IdempotencyKey(idempotencyKey));
    }

    /** 创建默认发布模式的命令，保留已构造幂等值对象的类型安全边界。 */
    ActivateRoutePolicyCommand(ValidatedRoutePolicyDocument validatedDocument, IdempotencyKey idempotencyKey) {
        this(PolicyActivationMode.PUBLISH, validatedDocument, null, null, idempotencyKey);
    }

    /** 创建只携带目标版本、校验和与幂等键的显式回滚命令。 */
    static ActivateRoutePolicyCommand rollback(
            String targetVersion, String targetChecksum, IdempotencyKey idempotencyKey) {
        return new ActivateRoutePolicyCommand(
                PolicyActivationMode.ROLLBACK, null, targetVersion, targetChecksum, idempotencyKey);
    }

    /** 以文本幂等键创建显式回滚命令，完整 bundle 不得进入该命令。 */
    static ActivateRoutePolicyCommand rollback(
            String targetVersion, String targetChecksum, String idempotencyKey) {
        return rollback(targetVersion, targetChecksum, new IdempotencyKey(idempotencyKey));
    }
}
