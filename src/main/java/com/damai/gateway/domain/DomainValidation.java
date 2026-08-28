package com.damai.gateway.domain;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/** 领域 record 共享的小型无依赖校验工具，统一执行规范化、防御复制与敏感属性脱敏。 */
public final class DomainValidation {

    /** 领域层接受的 HTTP 方法格式，仅允许大写英文字母。 */
    private static final Pattern HTTP_METHOD = Pattern.compile("[A-Z]+");
    /** Bundle 校验和必须是小写十六进制 SHA-256 文本。 */
    private static final Pattern SHA256_CHECKSUM = Pattern.compile("^[a-f0-9]{64}$");
    /** 命中后必须遮盖属性值的敏感键片段，比较时不区分大小写。 */
    private static final Set<String> SENSITIVE_KEY_PARTS = Set.of(
            "authorization", "body", "cookie", "key", "nonce", "password", "secret", "signature", "token");

    /** 工具类不允许实例化。 */
    private DomainValidation() {}

    /** 校验必填文本并去除首尾空白。 */
    public static String requiredText(String field, String value) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(field + " must not be blank");
        }
        return value.trim();
    }

    /** 规范化可选文本；允许 {@code null}，但不允许显式空白值。 */
    public static String optionalText(String field, String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        if (trimmed.isEmpty()) {
            throw new IllegalArgumentException(field + " must not be blank when present");
        }
        return trimmed;
    }

    /** 校验策略版本格式，避免不同来源采用无法排序的自由文本。 */
    public static String policyVersion(String value) {
        return SemVer.parse(value).value();
    }

    /** 按 SemVer 2.0.0 precedence 比较两个策略版本。 */
    public static int comparePolicyVersions(String left, String right) {
        return SemVer.parse(left).compareTo(SemVer.parse(right));
    }

    /** 校验规范化策略载荷的 SHA-256 小写十六进制校验和。 */
    public static String sha256Checksum(String value) {
        Objects.requireNonNull(value, "checksum must not be null");
        // 校验和本身就是传输契约，不能修剪或大小写归一化后再接受伪造输入。
        if (value.isBlank() || !value.equals(value.trim()) || !SHA256_CHECKSUM.matcher(value).matches()) {
            throw new IllegalArgumentException("checksum must be a 64-character SHA-256 hex value");
        }
        return value;
    }

    /** 将 HTTP 方法规范化为大写并拒绝非字母字符。 */
    public static String httpMethod(String value) {
        String method = requiredText("method", value).toUpperCase(java.util.Locale.ROOT);
        if (!HTTP_METHOD.matcher(method).matches()) {
            throw new IllegalArgumentException("method must contain only letters");
        }
        return method;
    }

    /** 校验列表及其元素非空，并返回不可修改副本。 */
    public static <T> List<T> immutableList(String field, List<T> values) {
        Objects.requireNonNull(values, field + " must not be null");
        if (values.stream().anyMatch(Objects::isNull)) {
            throw new IllegalArgumentException(field + " must not contain null");
        }
        return List.copyOf(values);
    }

    /** 校验集合及其元素非空，并返回不可修改副本。 */
    public static <T> Set<T> immutableSet(String field, Set<T> values) {
        Objects.requireNonNull(values, field + " must not be null");
        if (values.stream().anyMatch(Objects::isNull)) {
            throw new IllegalArgumentException(field + " must not contain null");
        }
        return Set.copyOf(values);
    }

    /** 校验映射及其键值非空，并返回不可修改副本。 */
    public static <K, V> Map<K, V> immutableMap(String field, Map<K, V> values) {
        Objects.requireNonNull(values, field + " must not be null");
        if (values.entrySet().stream().anyMatch(entry -> entry.getKey() == null || entry.getValue() == null)) {
            throw new IllegalArgumentException(field + " must not contain null keys or values");
        }
        return Map.copyOf(values);
    }

    /** 校验整数不小于零。 */
    public static int nonNegative(String field, int value) {
        if (value < 0) {
            throw new IllegalArgumentException(field + " must be non-negative");
        }
        return value;
    }

    /** 校验长整数严格大于零。 */
    public static long positive(String field, long value) {
        if (value <= 0) {
            throw new IllegalArgumentException(field + " must be positive");
        }
        return value;
    }

    /** 校验整数严格大于零。 */
    public static int positive(String field, int value) {
        if (value <= 0) {
            throw new IllegalArgumentException(field + " must be positive");
        }
        return value;
    }

    /** 校验值位于标准 HTTP 状态码区间 100～599。 */
    public static int statusCode(String field, int value) {
        if (value < 100 || value > 599) {
            throw new IllegalArgumentException(field + " must be an HTTP status code");
        }
        return value;
    }

    /** 根据 {@code allowZero} 校验持续时间为正数或非负数。 */
    public static Duration duration(String field, Duration value, boolean allowZero) {
        Objects.requireNonNull(value, field + " must not be null");
        if (value.isNegative() || (!allowZero && value.isZero())) {
            throw new IllegalArgumentException(field + " must be " + (allowZero ? "non-negative" : "positive"));
        }
        return value;
    }

    /** 防御复制属性，并遮盖可能携带秘密或原始请求数据的属性值。 */
    public static Map<String, String> sanitizedAttributes(Map<String, String> attributes) {
        Objects.requireNonNull(attributes, "attributes must not be null");
        return attributes.entrySet().stream()
                .map(entry -> {
                    String key = requiredText("attribute key", entry.getKey());
                    String value = requiredText("attribute value", entry.getValue());
                    // 在审计对象创建前完成脱敏，避免后续日志或消息适配器误输出敏感值。
                    return Map.entry(key, isSensitiveKey(key) ? "[REDACTED]" : value);
                })
                .collect(Collectors.toUnmodifiableMap(Map.Entry::getKey, Map.Entry::getValue));
    }

    /** 判断属性名是否包含已知敏感语义。 */
    private static boolean isSensitiveKey(String key) {
        String normalized = key.toLowerCase(java.util.Locale.ROOT);
        return SENSITIVE_KEY_PARTS.stream().anyMatch(normalized::contains);
    }
}
