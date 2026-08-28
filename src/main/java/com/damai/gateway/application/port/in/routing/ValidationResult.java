package com.damai.gateway.application.port.in.routing;

import com.damai.gateway.domain.DomainValidation;

import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * 路由策略校验结果；只表达是否可激活和非敏感违规项，不执行激活动作。
 *
 * @param valid 没有违规项时为 true
 * @param version 被校验策略包版本；原始文档无法安全读取时为空
 * @param checksum 被校验策略包校验和；原始文档无法安全读取时为空
 * @param violations 稳定顺序的校验违规项
 */
public record ValidationResult(
        boolean valid, Optional<String> version, Optional<String> checksum, List<PolicyViolation> violations) {

    /** 创建校验结果并保证 valid 与违规列表一致。 */
    public ValidationResult {
        version = requiredOptional("version", version, DomainValidation::policyVersion);
        checksum = requiredOptional("checksum", checksum, DomainValidation::sha256Checksum);
        Objects.requireNonNull(violations, "violations must not be null");
        if (violations.stream().anyMatch(Objects::isNull)) {
            throw new IllegalArgumentException("violations must not contain null");
        }
        // 校验器可能来自不同实现；在契约边界统一排序，保证相同文档每次返回相同顺序且不丢项。
        violations = violations.stream()
                .sorted(Comparator.comparing(PolicyViolation::path)
                        .thenComparing(PolicyViolation::code)
                        .thenComparing(PolicyViolation::message))
                .toList();
        if (valid != violations.isEmpty()) {
            throw new IllegalArgumentException("valid must equal violations.isEmpty()");
        }
        // 有效结果必须能被后续激活/审计唯一定位；元数据缺失只能表示 invalid。
        if (valid && (version.isEmpty() || checksum.isEmpty())) {
            throw new IllegalArgumentException("valid result requires version and checksum");
        }
    }

    /** 返回不可修改的违规列表，防止管理响应篡改应用结果。 */
    @Override
    public List<PolicyViolation> violations() {
        return List.copyOf(violations);
    }

    /** 校验可选的候选元数据，允许 schema 失败发生在字段可读取之前。 */
    private static Optional<String> requiredOptional(
            String field, Optional<String> value, java.util.function.UnaryOperator<String> validator) {
        Objects.requireNonNull(value, field + " must not be null");
        return value.map(text -> {
            if (text.isBlank()) {
                throw new IllegalArgumentException(field + " must not contain blank text");
            }
            return validator.apply(text);
        });
    }

}
