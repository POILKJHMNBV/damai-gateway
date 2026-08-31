package com.damai.gateway.infrastructure.redis;

import com.damai.gateway.application.port.out.StoredRoutePolicyDocument;
import com.fasterxml.jackson.core.StreamReadFeature;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.erdtman.jcs.JsonCanonicalizer;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/**
 * 持久化边界的轻量完整性校验器。
 *
 * <p>它只确认存储文档的 JSON 形状、顶层 checksum 与原文一致，不承担 T025 的 schema、语义
 * 或 SemVer admission；这样损坏记录会被拒绝，而可信校验仍只由 application service 负责。</p>
 */
final class JsonIntegrityVerifier {

    /** 使用严格 parser 防止重复键和尾随 JSON 值掩盖损坏。 */
    private static final ObjectMapper MAPPER = new ObjectMapper(
            com.fasterxml.jackson.core.JsonFactory.builder()
                    .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
                    .build()).enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);

    /** 工具类不允许实例化。 */
    private JsonIntegrityVerifier() {}

    /**
     * 验证持久化文档的原始 JSON 与保存 checksum 完全匹配。
     *
     * @param document Redis 或 LKG 读出的策略文档
     * @return 原样返回通过验证的文档
     * @throws RedisDataIntegrityException 结构、尾随 token 或 checksum 不一致
     */
    static StoredRoutePolicyDocument verify(StoredRoutePolicyDocument document) {
        try {
            JsonNode root = MAPPER.readTree(document.rawJson());
            if (!(root instanceof ObjectNode object) || object.get("checksum") == null
                    || !object.get("checksum").isTextual()
                    || !document.checksum().equals(object.get("checksum").textValue())) {
                throw new RedisDataIntegrityException("stored policy checksum metadata is inconsistent");
            }
            JsonNode checksum = object.remove("checksum");
            String canonical = new JsonCanonicalizer(MAPPER.writeValueAsString(object)).getEncodedString();
            String actual = sha256(canonical.getBytes(StandardCharsets.UTF_8));
            if (!MessageDigest.isEqual(
                    document.checksum().getBytes(StandardCharsets.US_ASCII),
                    actual.getBytes(StandardCharsets.US_ASCII))) {
                throw new RedisDataIntegrityException("stored policy checksum does not match raw JSON");
            }
            object.put("checksum", checksum.textValue());
            return document;
        } catch (RedisDataIntegrityException exception) {
            throw exception;
        } catch (Exception exception) {
            throw new RedisDataIntegrityException("stored policy JSON is damaged", exception);
        }
    }

    /** 计算固定 SHA-256 摘要，供本地镜像 envelope 使用。 */
    static String sha256(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is required by the JDK", exception);
        }
    }
}
