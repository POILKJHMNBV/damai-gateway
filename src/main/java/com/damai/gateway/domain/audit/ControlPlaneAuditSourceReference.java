package com.damai.gateway.domain.audit;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Objects;

/**
 * 控制面审计来源引用。
 *
 * <p>本值对象把来源事件的原始 sourceId 映射为固定 V1 域、长度前缀 UTF-8 帧的 SHA-256
 * 引用。它只保存安全外部值，不保留原始 sourceId，因此审计事件、日志和指标没有泄漏原值的
 * 字段通道；输入长度沿用来源事件的 1～256 个 Java 字符边界。</p>
 *
 * @param value 对外暴露的安全引用，格式为 {@code source:v1:<64 位小写 SHA-256 摘要>}
 */
public record ControlPlaneAuditSourceReference(String value) {

    /** 控制面审计来源引用的固定协议域；改变该值等同于协议升级。 */
    public static final String DOMAIN = "damai.gateway.route-policy.audit-source-reference.v1";
    /** 对外引用的固定前缀，避免摘要被误解为原始来源标识。 */
    public static final String EXTERNAL_PREFIX = "source:v1:";
    /** 来源标识的最大字符数，与 RoutePolicySourceEvent 的既有边界保持一致。 */
    public static final int MAX_SOURCE_ID_CHARS = 256;

    /** 创建安全引用并拒绝任何不符合固定外部格式的值。 */
    public ControlPlaneAuditSourceReference {
        Objects.requireNonNull(value, "value must not be null");
        if (!value.matches("source:v1:[a-f0-9]{64}")) {
            throw new IllegalArgumentException("source reference must use the fixed V1 format");
        }
    }

    /**
     * 将已由来源事件边界规范化的 sourceId 映射为安全引用。
     *
     * @param sourceId 来源事件保留的精确 sourceId；不会再次 trim 或改写
     * @return 不包含原始 sourceId 的确定性安全引用
     */
    public static ControlPlaneAuditSourceReference fromSourceId(String sourceId) {
        Objects.requireNonNull(sourceId, "sourceId must not be null");
        if (sourceId.isEmpty() || sourceId.length() > MAX_SOURCE_ID_CHARS) {
            throw new IllegalArgumentException("sourceId length must be between 1 and 256");
        }

        MessageDigest digest = sha256();
        // 仅保留摘要，且使用长度前缀区分字段边界，保证任意合法字符都可映射而不产生拼接歧义。
        updateFramedUtf8(digest, DOMAIN);
        updateFramedUtf8(digest, sourceId);
        return new ControlPlaneAuditSourceReference(EXTERNAL_PREFIX + HexFormat.of().formatHex(digest.digest()));
    }

    /** 将一个字段以 4-byte unsigned big-endian 长度和精确 UTF-8 字节加入摘要。 */
    private static void updateFramedUtf8(MessageDigest digest, String value) {
        byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
        int length = bytes.length;
        digest.update((byte) (length >>> 24));
        digest.update((byte) (length >>> 16));
        digest.update((byte) (length >>> 8));
        digest.update((byte) length);
        digest.update(bytes);
    }

    /** SHA-256 是 Java 17 必需算法；运行时缺失表示不可恢复的安全配置错误。 */
    private static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }
}
