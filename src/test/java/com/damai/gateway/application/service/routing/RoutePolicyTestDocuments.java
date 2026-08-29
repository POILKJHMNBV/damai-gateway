package com.damai.gateway.application.service.routing;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.io.InputStream;

/** 测试专用策略文档工厂；只生成显式字段，不模拟 schema default。 */
final class RoutePolicyTestDocuments {

    static final ObjectMapper MAPPER = new ObjectMapper();
    private static final String VALID_RESOURCE = "/routing/valid-route-policy-without-checksum.json";

    /** 工具类不允许实例化。 */
    private RoutePolicyTestDocuments() {}

    /** 读取 schema-valid 且尚未附加 checksum 的最小完整策略。 */
    static ObjectNode validWithoutChecksum() {
        try (InputStream input = RoutePolicyTestDocuments.class.getResourceAsStream(VALID_RESOURCE)) {
            if (input == null) {
                throw new IllegalStateException("valid route policy fixture is missing");
            }
            return (ObjectNode) MAPPER.readTree(input);
        } catch (IOException exception) {
            throw new IllegalStateException("valid route policy fixture cannot be read", exception);
        }
    }

    /** 按生产 JCS 边界附加正确 checksum，供映射与语义测试使用。 */
    static ObjectNode validWithChecksum() {
        ObjectNode document = validWithoutChecksum();
        document.put("checksum", JcsCanonicalizer.sha256WithoutChecksum(document));
        return document;
    }

    /** 将树写成 raw JSON，保留字段存在性和数组顺序。 */
    static String raw(JsonNode document) {
        try {
            return MAPPER.writeValueAsString(document);
        } catch (IOException exception) {
            throw new IllegalStateException("test document cannot be serialized", exception);
        }
    }
}
