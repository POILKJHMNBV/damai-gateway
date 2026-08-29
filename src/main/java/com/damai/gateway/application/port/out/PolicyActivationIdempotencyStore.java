package com.damai.gateway.application.port.out;

import java.util.concurrent.CompletionStage;

/**
 * 策略激活幂等记录端口；原子绑定幂等键与请求指纹，并以有限租约和保留上限避免无界状态。
 */
public interface PolicyActivationIdempotencyStore {

    /**
     * 原子占用幂等键。相同键和不同指纹必须返回冲突，不能覆盖已有绑定。
     *
     * @param idempotencyKey 已验证的 8～128 字符调用方幂等键，不得写入日志
     * @param operationFingerprint 激活模式与精确请求载荷计算出的 SHA-256 小写指纹
     * @param policy 有限处理租约、完成 TTL 与记录条目上限；complete 必须复用同一策略
     * @return 首次占用、处理中、已完成或冲突结果
     */
    CompletionStage<ActivationClaimResult> claim(
            ActivationIdempotencyKey idempotencyKey,
            ActivationOperationFingerprint operationFingerprint,
            ActivationIdempotencyPolicy policy);

    /**
     * 将已占用的相同键和指纹写为终态；实现必须拒绝指纹不匹配或租约所有权丢失。
     *
     * @param idempotencyKey 已占用幂等键
     * @param operationFingerprint 与 claim 完全相同的请求指纹
     * @param claimToken claim 返回的当前租约 fencing token
     * @param result 非敏感终态摘要
     * @param policy claim 时使用的同一有限策略；实现不得用新的 TTL 延长已占用状态
     * @return 完成信号
     */
    CompletionStage<Void> complete(
            ActivationIdempotencyKey idempotencyKey,
            ActivationOperationFingerprint operationFingerprint,
            ActivationClaimToken claimToken,
            StoredActivationResult result,
            ActivationIdempotencyPolicy policy);

    /**
     * 仅在尚未产生持久化副作用的瞬时失败后释放占用，使同一请求可安全重试。
     *
     * @param idempotencyKey 已占用幂等键
     * @param operationFingerprint 与 claim 完全相同的请求指纹
     * @param claimToken claim 返回的当前租约 fencing token
     * @return 释放完成信号；所有权已变化时通过异常完成
     *
     * <p>实现必须在并发 claim 下使用原子比较绑定；同键同指纹只能得到 CLAIMED、
     * IN_PROGRESS 或 COMPLETED，同键不同指纹只能得到 CONFLICT。完成记录必须带 TTL，
     * 重启后继续恢复未过期的终态；处理中租约到期后才允许重新 claim。只有尚未产生
     * 持久化副作用的瞬时失败可以 release，不能用 release 覆盖已提交的发布。</p>
     */
    CompletionStage<Void> release(
            ActivationIdempotencyKey idempotencyKey,
            ActivationOperationFingerprint operationFingerprint,
            ActivationClaimToken claimToken);
}
