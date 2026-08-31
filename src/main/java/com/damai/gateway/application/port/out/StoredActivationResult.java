package com.damai.gateway.application.port.out;

import com.damai.gateway.domain.DomainValidation;

import java.time.Instant;
import java.util.Optional;
import java.util.Set;

/**
 * 幂等记录中保存的非敏感激活结果摘要，不保存原始候选文档或幂等键。
 *
 * @param outcome 稳定结果分类
 * @param version 可选策略版本，候选不可解析时为空
 * @param checksum 可选策略校验和，候选不可解析时为空
 * @param revision 成功终态对应的持久化 revision；非成功终态为空
 * @param reference 成功终态对应的应用不透明提交引用；非成功终态为空
 * @param decisionCode 稳定且低基数的决策码
 * @param completedAt 终态完成时间
 */
public record StoredActivationResult(
        String outcome,
        String version,
        String checksum,
        Optional<Long> revision,
        Optional<ActivationCommitReference> reference,
        String decisionCode,
        Instant completedAt) {

    /** 必须对应已持久化活动文档的成功终态集合。 */
    private static final Set<String> SUCCESSFUL_OUTCOMES = Set.of("ACTIVATED", "ROLLED_BACK", "UNCHANGED");
    /**
     * T028 旧持久化格式的显式哨兵，只维持未迁移 adapter 的编译/读取兼容；
     * 它不代表 application 生成的提交关联，也不得用于新的成功 complete。
     */
    private static final ActivationCommitReference LEGACY_UNLINKED_REFERENCE =
            new ActivationCommitReference("legacy-unlinked-reference");

    /**
     * 保留旧 adapter 源码的编译兼容入口；成功终态必须改用显式 reference 构造器。
     *
     * <p>T028 尚未执行时，旧成功格式只能得到固定的未关联哨兵；它不会根据业务字段推导引用，
     * 也不能满足原始 reference 跨重启恢复。新的 application 成功路径禁止调用本构造器。</p>
     */
    public StoredActivationResult(
            String outcome,
            String version,
            String checksum,
            Optional<Long> revision,
            String decisionCode,
            Instant completedAt) {
        this(outcome, version, checksum, revision,
                SUCCESSFUL_OUTCOMES.contains(outcome)
                        ? Optional.of(LEGACY_UNLINKED_REFERENCE) : Optional.empty(),
                decisionCode, completedAt);
    }

    /** 创建持久化结果摘要并校验可选元数据。 */
    public StoredActivationResult {
        outcome = DomainValidation.requiredText("outcome", outcome);
        version = version == null ? null : DomainValidation.policyVersion(version);
        checksum = checksum == null ? null : DomainValidation.sha256Checksum(checksum);
        if (revision == null) {
            throw new IllegalArgumentException("revision must not be null");
        }
        if (reference == null) {
            throw new IllegalArgumentException("reference must not be null");
        }
        if (SUCCESSFUL_OUTCOMES.contains(outcome)) {
            if (version == null || checksum == null || revision.isEmpty() || reference.isEmpty()) {
                throw new IllegalArgumentException(
                        "successful activation result requires version, checksum, revision and reference");
            }
        } else if (revision.isPresent() || reference.isPresent()) {
            throw new IllegalArgumentException(
                    "non-successful activation result must not carry revision or reference");
        }
        revision.ifPresent(value -> {
            if (value <= 0) {
                throw new IllegalArgumentException("revision must be positive");
            }
        });
        decisionCode = DomainValidation.requiredText("decisionCode", decisionCode);
        if (completedAt == null) {
            throw new IllegalArgumentException("completedAt must not be null");
        }
    }
}
