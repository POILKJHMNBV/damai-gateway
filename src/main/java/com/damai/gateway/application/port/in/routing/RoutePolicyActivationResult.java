package com.damai.gateway.application.port.in.routing;

import com.damai.gateway.domain.DomainValidation;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;

/**
 * 路由策略激活结果；不携带底层存储或框架对象。
 *
 * @param outcome 激活结果分类
 * @param version 可选目标策略包版本；原始候选无法解析时为空
 * @param checksum 可选目标策略校验和；原始候选无法解析时为空
 * @param revision 成功终态的持久化正整数 revision；拒绝/冲突/来源不可用时为空
 * @param decisionCode 稳定的应用决策码
 * @param completedAt 操作完成时间
 */
public record RoutePolicyActivationResult(
        ActivationOutcome outcome,
        Optional<String> version,
        Optional<String> checksum,
        Optional<Long> revision,
        String decisionCode,
        Instant completedAt) {

    /** 创建激活结果并校验完成时间与结果分类的一致性。 */
    public RoutePolicyActivationResult {
        if (outcome == null || version == null || checksum == null || revision == null || completedAt == null) {
            throw new IllegalArgumentException("outcome, metadata, revision and completedAt must not be null");
        }
        version = version.map(DomainValidation::policyVersion);
        checksum = checksum.map(DomainValidation::sha256Checksum);
        revision.ifPresent(value -> {
            if (value <= 0) {
                throw new IllegalArgumentException("revision must be positive");
            }
        });
        if (requiresCommittedMetadata(outcome)
                && (version.isEmpty() || checksum.isEmpty() || revision.isEmpty())) {
            throw new IllegalArgumentException(
                    "successful activation outcome requires version, checksum and revision");
        }
        if (!requiresCommittedMetadata(outcome) && revision.isPresent()) {
            throw new IllegalArgumentException("non-successful activation outcome must not carry revision");
        }
        decisionCode = required("decisionCode", decisionCode);
    }

    /**
     * 使用可空元数据创建结果，便于应用服务将解析前失败映射为 Optional，而不传播 null。
     *
     * @param outcome 激活结果分类
     * @param version 可空目标版本
     * @param checksum 可空目标校验和
     * @param revision 可空持久化 revision；成功终态必须提供正整数
     * @param decisionCode 稳定决策码
     * @param completedAt 操作完成时间
     */
    public RoutePolicyActivationResult(
            ActivationOutcome outcome,
            String version,
            String checksum,
            Long revision,
            String decisionCode,
            Instant completedAt) {
        this(
                outcome,
                Optional.ofNullable(version),
                Optional.ofNullable(checksum),
                Optional.ofNullable(revision),
                decisionCode,
                completedAt);
    }

    /** 成功激活、回滚或幂等命中必须返回完整策略元数据，供管理面安全确认目标。 */
    private static boolean requiresCommittedMetadata(ActivationOutcome outcome) {
        return outcome == ActivationOutcome.ACTIVATED
                || outcome == ActivationOutcome.ROLLED_BACK
                || outcome == ActivationOutcome.UNCHANGED;
    }

    /** 校验结果文本字段，确保审计和管理输出具备稳定语义。 */
    private static String required(String field, String value) {
        Objects.requireNonNull(value, field + " must not be null");
        if (value.isBlank()) {
            throw new IllegalArgumentException(field + " must not be blank");
        }
        return value.trim();
    }
}
