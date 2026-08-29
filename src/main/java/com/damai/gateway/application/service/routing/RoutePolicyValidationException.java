package com.damai.gateway.application.service.routing;

import com.damai.gateway.application.port.in.routing.ValidationResult;

/**
 * 完整策略校验失败时携带安全诊断摘要的应用异常；异常不会携带原始 JSON 或领域包。
 */
final class RoutePolicyValidationException extends RuntimeException {

    /** 安全诊断只供当前应用边界映射，异常序列化时不携带结果对象。 */
    private final transient ValidationResult result;

    /**
     * 创建校验失败异常。
     *
     * @param result 只包含摘要和违规项的校验结果
     */
    RoutePolicyValidationException(ValidationResult result) {
        super("route policy validation failed");
        if (result == null || result.valid()) {
            throw new IllegalArgumentException("validation exception requires an invalid result");
        }
        this.result = result;
    }

    /** 返回安全校验摘要，供管理边界映射错误响应。 */
    ValidationResult result() {
        return result;
    }
}
