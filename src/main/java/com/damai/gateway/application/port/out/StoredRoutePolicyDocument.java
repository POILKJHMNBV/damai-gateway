package com.damai.gateway.application.port.out;

import com.damai.gateway.domain.DomainValidation;

import java.nio.charset.StandardCharsets;
import java.util.Objects;

/**
 * 持久化的原始路由策略文档；保留精确 JSON 文本，使启动恢复和回滚能够重新执行完整校验。
 * 该类型刻意不包含 {@code RoutePolicyBundle}，存储层不得从领域包反向序列化恢复 JSON。
 *
 * @param version 应用校验时确认的严格 SemVer 2.0.0 版本
 * @param checksum 应用校验时确认的原始小写 SHA-256 校验和
 * @param rawJson 未经反向序列化改写的原始 UTF-8 JSON，最大 1 MiB
 */
public record StoredRoutePolicyDocument(String version, String checksum, String rawJson) {

    /** 原始策略文档的最大 UTF-8 字节数，与入站候选边界保持一致。 */
    public static final int MAX_UTF8_BYTES = 1_048_576;

    /** 创建可重验证的持久化文档并校验元数据和大小边界。 */
    public StoredRoutePolicyDocument {
        version = DomainValidation.policyVersion(version);
        checksum = DomainValidation.sha256Checksum(checksum);
        Objects.requireNonNull(rawJson, "rawJson must not be null");
        if (rawJson.isBlank()) {
            throw new IllegalArgumentException("rawJson must not be blank");
        }
        if (rawJson.getBytes(StandardCharsets.UTF_8).length > MAX_UTF8_BYTES) {
            throw new IllegalArgumentException("rawJson exceeds the maximum stored document size");
        }
    }

    /** 文档可能包含敏感策略信息，诊断文本只输出安全元数据。 */
    @Override
    public String toString() {
        return "StoredRoutePolicyDocument[version=" + version + ", checksum=" + checksum + ", rawJson=[REDACTED]]";
    }
}
