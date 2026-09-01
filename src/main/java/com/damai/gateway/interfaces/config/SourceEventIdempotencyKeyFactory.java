package com.damai.gateway.interfaces.config;

import com.damai.gateway.application.port.in.routing.IdempotencyKey;
import com.damai.gateway.application.port.in.routing.RoutePolicySourceEvent;
import com.damai.gateway.application.port.in.routing.RoutePolicySourceEventStatus;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Objects;
import java.util.Optional;

/**
 * 生成来源事件 V1 发布幂等键。
 *
 * <p>本类型只编码固定 domain、来源标识与未经改写的 raw JSON；进程内 sequence 明确排除，
 * 因而同一来源和精确原文在实例重启后仍产生相同键。非 AVAILABLE 事件没有候选，也不得生成键。</p>
 */
public final class SourceEventIdempotencyKeyFactory {

    /** 来源事件键协议的固定 V1 domain；修改该值等同于协议升级。 */
    public static final String SOURCE_EVENT_KEY_V1_DOMAIN = "damai.gateway.route-policy.source-event.v1";

    /**
     * 为可用来源事件生成小写 SHA-256 幂等键。
     *
     * @param event 有界来源事件
     * @return AVAILABLE 的确定性幂等键；无候选状态返回 empty
     */
    public Optional<IdempotencyKey> create(RoutePolicySourceEvent event) {
        Objects.requireNonNull(event, "event must not be null");
        if (event.status() != RoutePolicySourceEventStatus.AVAILABLE) {
            return Optional.empty();
        }

        MessageDigest digest = sha256();
        // 逐字段更新摘要等价于对完整帧求摘要，并避免为最大 1 MiB 候选再分配一份完整帧。
        updateFramedUtf8(digest, SOURCE_EVENT_KEY_V1_DOMAIN);
        updateFramedUtf8(digest, event.sourceId());
        updateFramedUtf8(digest, event.candidate().orElseThrow().json());
        return Optional.of(new IdempotencyKey(HexFormat.of().formatHex(digest.digest())));
    }

    /** 将一个精确 UTF-8 字段按 4-byte unsigned big-endian 长度前缀加入摘要。 */
    private static void updateFramedUtf8(MessageDigest digest, String value) {
        byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
        int length = bytes.length;
        digest.update((byte) (length >>> 24));
        digest.update((byte) (length >>> 16));
        digest.update((byte) (length >>> 8));
        digest.update((byte) length);
        digest.update(bytes);
    }

    /** SHA-256 是 Java 17 必需算法；若运行时缺失则以明确的不可恢复配置错误终止。 */
    private static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }
}
