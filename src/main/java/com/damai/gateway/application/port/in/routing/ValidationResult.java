package com.damai.gateway.application.port.in.routing;

import java.util.List;
import java.util.Objects;

/**
 * 路由策略校验结果；只表达是否可激活和非敏感违规项，不执行激活动作。
 *
 * @param valid 没有违规项时为 true
 * @param version 被校验策略包版本
 * @param checksum 被校验策略包校验和
 * @param violations 稳定顺序的校验违规项
 */
public record ValidationResult(boolean valid, String version, String checksum, List<PolicyViolation> violations) {

    /** 创建校验结果并保证 valid 与违规列表一致。 */
    public ValidationResult {
        version = required("version", version);
        checksum = required("checksum", checksum);
        Objects.requireNonNull(violations, "violations must not be null");
        if (violations.stream().anyMatch(Objects::isNull)) {
            throw new IllegalArgumentException("violations must not contain null");
        }
        violations = List.copyOf(violations);
        if (valid != violations.isEmpty()) {
            throw new IllegalArgumentException("valid must equal violations.isEmpty()");
        }
    }

    /** 返回不可修改的违规列表，防止管理响应篡改应用结果。 */
    @Override
    public List<PolicyViolation> violations() {
        return List.copyOf(violations);
    }

    /** 校验结果文本字段。 */
    private static String required(String field, String value) {
        Objects.requireNonNull(value, field + " must not be null");
        if (value.isBlank()) {
            throw new IllegalArgumentException(field + " must not be blank");
        }
        return value.trim();
    }
}
