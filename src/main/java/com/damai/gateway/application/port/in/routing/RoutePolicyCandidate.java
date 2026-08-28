package com.damai.gateway.application.port.in.routing;

import java.nio.charset.StandardCharsets;
import java.util.Objects;

/**
 * 尚未解析为领域模型的原始策略候选文档；只负责输入边界和大小上限，不承担 schema 语义判断。
 *
 * @param json UTF-8 JSON 文档文本，最大 1 MiB
 */
public record RoutePolicyCandidate(String json) {

    /** 原始候选文档的最大 UTF-8 字节数，防止校验边界接收无界输入。 */
    public static final int MAX_UTF8_BYTES = 1_048_576;

    /** 创建候选文档并校验其存在、非空及有限大小。 */
    public RoutePolicyCandidate {
        Objects.requireNonNull(json, "json must not be null");
        if (json.isBlank()) {
            throw new IllegalArgumentException("json must not be blank");
        }
        if (json.getBytes(StandardCharsets.UTF_8).length > MAX_UTF8_BYTES) {
            throw new IllegalArgumentException("json exceeds the maximum candidate size");
        }
    }

    /** 原始文档包含敏感配置时也不得进入诊断文本。 */
    @Override
    public String toString() {
        return "RoutePolicyCandidate[json=[REDACTED]]";
    }
}
