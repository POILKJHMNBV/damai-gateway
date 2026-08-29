package com.damai.gateway.domain;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/** 领域 record 共享的小型无依赖校验工具，统一执行规范化、防御复制与安全属性白名单校验。 */
public final class DomainValidation {

    /** 领域层接受的 HTTP 方法格式，仅允许大写英文字母。 */
    private static final Pattern HTTP_METHOD = Pattern.compile("[A-Z]+");
    /** Bundle 校验和必须是小写十六进制 SHA-256 文本。 */
    private static final Pattern SHA256_CHECKSUM = Pattern.compile("^[a-f0-9]{64}$");
    /** 单个领域结果最多携带的安全属性数量，防止审计或拒绝链路产生无界载荷。 */
    private static final int MAX_SAFE_ATTRIBUTES = 16;
    /** 单个安全属性值的最大字符数。 */
    private static final int MAX_SAFE_ATTRIBUTE_VALUE_LENGTH = 256;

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

    /** 校验持续时间满足正数/非负规则且不超过统一硬上限。 */
    public static Duration boundedDuration(
            String field, Duration value, boolean allowZero, Duration maximum) {
        Duration validated = duration(field, value, allowZero);
        Objects.requireNonNull(maximum, "maximum must not be null");
        if (validated.compareTo(maximum) > 0) {
            throw new IllegalArgumentException(field + " must not exceed " + maximum);
        }
        return validated;
    }

    /** 校验整数位于包含端点的安全范围。 */
    public static int boundedInt(String field, int value, int minimum, int maximum) {
        if (value < minimum || value > maximum) {
            throw new IllegalArgumentException(field + " must be between " + minimum + " and " + maximum);
        }
        return value;
    }

    /** 校验长整数位于包含端点的安全范围。 */
    public static long boundedLong(String field, long value, long minimum, long maximum) {
        if (value < minimum || value > maximum) {
            throw new IllegalArgumentException(field + " must be between " + minimum + " and " + maximum);
        }
        return value;
    }

    /** 校验集合、列表或映射条目数不超过控制面硬上限。 */
    public static void maximumSize(String field, int size, int maximum) {
        if (size > maximum) {
            throw new IllegalArgumentException(field + " must contain at most " + maximum + " entries");
        }
    }

    /**
     * 按显式键白名单校验安全属性；未知键直接拒绝，避免依赖名称猜测执行不可靠的自动脱敏。
     */
    public static Map<String, String> validatedSafeAttributes(
            String field, Map<String, String> attributes, Set<String> allowedKeys) {
        Objects.requireNonNull(attributes, "attributes must not be null");
        Objects.requireNonNull(allowedKeys, "allowedKeys must not be null");
        if (attributes.size() > MAX_SAFE_ATTRIBUTES) {
            throw new IllegalArgumentException(field + " exceeds the safe attribute count limit");
        }
        return attributes.entrySet().stream()
                .map(entry -> {
                    String key = requiredText("attribute key", entry.getKey());
                    String value = requiredText("attribute value", entry.getValue());
                    // 只有由领域契约批准的低基数分类键才能离开当前决策边界。
                    if (!allowedKeys.contains(key)) {
                        throw new IllegalArgumentException(field + " contains an unapproved attribute key: " + key);
                    }
                    if (value.length() > MAX_SAFE_ATTRIBUTE_VALUE_LENGTH
                            || value.indexOf('\r') >= 0 || value.indexOf('\n') >= 0) {
                        throw new IllegalArgumentException(field + " contains an unsafe attribute value");
                    }
                    return Map.entry(key, value);
                })
                .collect(Collectors.toUnmodifiableMap(Map.Entry::getKey, Map.Entry::getValue));
    }
}
