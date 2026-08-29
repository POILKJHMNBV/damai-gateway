package com.damai.gateway.application.service.routing;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.erdtman.jcs.JsonCanonicalizer;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Objects;

/**
 * RFC 8785 JSON Canonicalization Scheme 的无状态边界。
 *
 * <p>底层实现使用 ECMAScript NumberToJSON 兼容算法处理 IEEE-754 边界；本类负责
 * JsonNode 输入、顶层 checksum 排除、UTF-8 SHA-256 和常量时间比较。输入树不会被
 * 修改，数组顺序保持原样，也不会读取或物化 JSON Schema 的 default。</p>
 */
final class JcsCanonicalizer {

    /** 仅用于把 JsonNode 写成等价 JSON 的无状态 mapper，不启用 default 或类型绑定。 */
    private static final ObjectMapper MAPPER = new ObjectMapper();

    /** 工具类不允许实例化。 */
    private JcsCanonicalizer() {}

    /**
     * 将 JSON 树编码为 RFC 8785 canonical JSON。
     *
     * @param node 已解析的 JSON 值
     * @return canonical JSON 文本
     * @throws IllegalArgumentException 输入包含 JCS/I-JSON 不支持的值
     */
    static String canonicalize(JsonNode node) {
        Objects.requireNonNull(node, "node must not be null");
        try {
            // Jackson 只把树写回等价 JSON；真正的键排序、字符串转义和 NumberToJSON
            // 均由 JCS 实现完成，避免 Java 17 浮点文本算法造成跨语言 checksum 偏差。
            if (node.isObject()) {
                return new JsonCanonicalizer(MAPPER.writeValueAsString(node)).getEncodedString();
            }
            // java-json-canonicalization 1.1 的入口要求对象根；用空键对象包裹任意 JSON
            // 值后只取其 canonical value，不改变数组顺序或数值/字符串语义。
            ObjectNode wrapper = MAPPER.createObjectNode();
            wrapper.set("", node);
            String canonicalWrapper = new JsonCanonicalizer(MAPPER.writeValueAsString(wrapper))
                    .getEncodedString();
            return canonicalWrapper.substring(4, canonicalWrapper.length() - 1);
        } catch (JsonProcessingException exception) {
            throw new IllegalArgumentException("JSON tree cannot be serialized", exception);
        } catch (IOException exception) {
            throw new IllegalArgumentException("JSON value is not valid JCS/I-JSON", exception);
        }
    }

    /**
     * 仅移除顶层 checksum 后执行 canonicalization；嵌套同名字段仍属于文档内容。
     *
     * @param document 顶层 JSON 对象
     * @return 排除顶层 checksum 的 canonical JSON
     */
    static String canonicalizeWithoutChecksum(JsonNode document) {
        if (!(document instanceof ObjectNode object)) {
            throw new IllegalArgumentException("document must be a JSON object");
        }
        ObjectNode copy = object.deepCopy();
        copy.remove("checksum");
        return canonicalize(copy);
    }

    /**
     * 计算排除顶层 checksum 后的 UTF-8 SHA-256 小写摘要。
     *
     * @param document 顶层 JSON 对象
     * @return 64 位小写十六进制摘要
     */
    static String sha256WithoutChecksum(JsonNode document) {
        byte[] bytes = canonicalizeWithoutChecksum(document).getBytes(StandardCharsets.UTF_8);
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is required by the JDK", exception);
        }
    }

    /**
     * 严格比较声明摘要与实际摘要；不接受大小写、空白或长度修正。
     *
     * @param document 顶层 JSON 对象
     * @param expectedChecksum 文档声明的小写 64 位摘要
     * @return 格式和摘要均完全匹配时为 true
     */
    static boolean checksumMatches(JsonNode document, String expectedChecksum) {
        if (expectedChecksum == null || !expectedChecksum.matches("[a-f0-9]{64}")) {
            return false;
        }
        byte[] expected = expectedChecksum.getBytes(StandardCharsets.US_ASCII);
        byte[] actual = sha256WithoutChecksum(document).getBytes(StandardCharsets.US_ASCII);
        return MessageDigest.isEqual(expected, actual);
    }
}
