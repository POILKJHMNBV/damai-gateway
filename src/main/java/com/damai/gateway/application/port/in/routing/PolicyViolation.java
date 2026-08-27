package com.damai.gateway.application.port.in.routing;

import java.util.Objects;

/**
 * 策略校验中的单项安全错误；消息只描述配置位置和规则，不承载运行时敏感数据。
 *
 * @param code 稳定的校验码
 * @param path 配置字段路径
 * @param message 面向运维的非敏感说明
 */
public record PolicyViolation(String code, String path, String message) {

    /** 创建不可变校验错误并拒绝空字段。 */
    public PolicyViolation {
        code = required("code", code);
        path = required("path", path);
        message = required("message", message);
    }

    /** 校验文本字段，防止无意义的错误结果进入管理边界。 */
    private static String required(String field, String value) {
        Objects.requireNonNull(value, field + " must not be null");
        if (value.isBlank()) {
            throw new IllegalArgumentException(field + " must not be blank");
        }
        return value.trim();
    }
}
