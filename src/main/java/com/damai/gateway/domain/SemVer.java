package com.damai.gateway.domain;

import java.util.List;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * 严格的 SemVer 2.0.0 值对象；负责发布版本的语法校验和 precedence 比较。
 *
 * <p>构造后保留原始合法文本，构建元数据不参与 precedence；数字 prerelease
 * 标识禁止前导零，避免不同实现对同一发布顺序产生分歧。</p>
 */
public final class SemVer implements Comparable<SemVer> {

    /** 主版本、次版本和修订版本的严格无前导零格式。 */
    private static final Pattern CORE = Pattern.compile("(0|[1-9][0-9]*)\\.(0|[1-9][0-9]*)\\.(0|[1-9][0-9]*)");
    /** prerelease/build 标识允许的 ASCII 字符集合。 */
    private static final Pattern IDENTIFIER = Pattern.compile("[0-9A-Za-z-]+");

    /** 完整版本文本，包含可选 prerelease 和 build metadata。 */
    private final String value;
    /** 主版本、次版本、修订版本；保留文本以支持任意长度数字。 */
    private final List<String> core;
    /** prerelease 标识列表；无 prerelease 时为空。 */
    private final List<String> prerelease;

    private SemVer(String value, List<String> core, List<String> prerelease) {
        this.value = value;
        this.core = List.copyOf(core);
        this.prerelease = List.copyOf(prerelease);
    }

    /**
     * 解析并校验 SemVer 2.0.0 文本。
     *
     * @param value 完整版本文本，不允许首尾空白
     * @return 严格版本值对象
     * @throws IllegalArgumentException 文本不符合 SemVer 2.0.0
     */
    public static SemVer parse(String value) {
        Objects.requireNonNull(value, "version must not be null");
        if (value.isBlank() || !value.equals(value.trim()) || value.length() > 64) {
            throw new IllegalArgumentException("version must use SemVer 2.0.0");
        }

        String[] buildParts = value.split("\\+", -1);
        if (buildParts.length > 2 || (buildParts.length == 2 && !validIdentifiers(buildParts[1], false))) {
            throw new IllegalArgumentException("version must use SemVer 2.0.0");
        }
        String[] prereleaseParts = buildParts[0].split("-", -1);
        String coreText = prereleaseParts[0];
        List<String> prerelease = List.of();
        if (prereleaseParts.length > 1) {
            String prereleaseText = String.join("-", java.util.Arrays.copyOfRange(prereleaseParts, 1, prereleaseParts.length));
            if (!validIdentifiers(prereleaseText, true)) {
                throw new IllegalArgumentException("version must use SemVer 2.0.0");
            }
            prerelease = List.of(prereleaseText.split("\\.", -1));
        }
        java.util.regex.Matcher matcher = CORE.matcher(coreText);
        if (!matcher.matches()) {
            throw new IllegalArgumentException("version must use SemVer 2.0.0");
        }
        return new SemVer(value, List.of(matcher.group(1), matcher.group(2), matcher.group(3)), prerelease);
    }

    /** 返回经过严格校验的完整版本文本。 */
    public String value() {
        return value;
    }

    /** 按 SemVer 2.0.0 precedence 比较版本，忽略 build metadata。 */
    @Override
    public int compareTo(SemVer other) {
        Objects.requireNonNull(other, "other must not be null");
        for (int i = 0; i < core.size(); i++) {
            int result = compareNumeric(core.get(i), other.core.get(i));
            if (result != 0) {
                return result;
            }
        }
        if (prerelease.isEmpty() && other.prerelease.isEmpty()) {
            return 0;
        }
        if (prerelease.isEmpty()) {
            return 1;
        }
        if (other.prerelease.isEmpty()) {
            return -1;
        }
        for (int i = 0; i < Math.min(prerelease.size(), other.prerelease.size()); i++) {
            int result = compareIdentifier(prerelease.get(i), other.prerelease.get(i));
            if (result != 0) {
                return result;
            }
        }
        return Integer.compare(prerelease.size(), other.prerelease.size());
    }

    /** 校验点号分隔的标识；prerelease 的数字标识不能有前导零。 */
    private static boolean validIdentifiers(String text, boolean prerelease) {
        if (text.isEmpty()) {
            return false;
        }
        for (String identifier : text.split("\\.", -1)) {
            if (!IDENTIFIER.matcher(identifier).matches()) {
                return false;
            }
            if (prerelease && identifier.chars().allMatch(Character::isDigit)
                    && identifier.length() > 1 && identifier.startsWith("0")) {
                return false;
            }
        }
        return true;
    }

    /** 比较不带符号的大整数文本，避免把合法超长版本截断为 long。 */
    private static int compareNumeric(String left, String right) {
        int lengthResult = Integer.compare(left.length(), right.length());
        return lengthResult != 0 ? lengthResult : left.compareTo(right);
    }

    /** 按 SemVer 规则比较 prerelease 数字与非数字标识。 */
    private static int compareIdentifier(String left, String right) {
        boolean leftNumeric = left.chars().allMatch(Character::isDigit);
        boolean rightNumeric = right.chars().allMatch(Character::isDigit);
        if (leftNumeric && rightNumeric) {
            return compareNumeric(left, right);
        }
        if (leftNumeric != rightNumeric) {
            return leftNumeric ? -1 : 1;
        }
        return left.compareTo(right);
    }

    /** 返回完整版本文本。 */
    @Override
    public String toString() {
        return value;
    }

    /** SemVer 值对象按完整文本相等，build metadata 因而仍保留身份区分。 */
    @Override
    public boolean equals(Object other) {
        return other instanceof SemVer that && value.equals(that.value);
    }

    /** 与完整版本文本一致的哈希值。 */
    @Override
    public int hashCode() {
        return value.hashCode();
    }
}
