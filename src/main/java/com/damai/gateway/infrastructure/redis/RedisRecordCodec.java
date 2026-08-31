package com.damai.gateway.infrastructure.redis;

import com.damai.gateway.application.port.out.ActivationClaimToken;
import com.damai.gateway.application.port.out.ActivationCommitReference;
import com.damai.gateway.application.port.out.ActivationOperationFingerprint;
import com.damai.gateway.application.port.out.SnapshotCommitOutcome;
import com.damai.gateway.application.port.out.SnapshotCommitReceipt;
import com.damai.gateway.application.port.out.StoredActivationResult;
import com.damai.gateway.application.port.out.StoredRoutePolicyDocument;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.time.Instant;
import java.util.Optional;

/**
 * Redis value 编解码边界；所有记录均使用显式字段，避免 Jackson Optional/默认值变化影响恢复。
 * 原始策略 JSON 只作为字符串字段保存，因此不会被重新格式化。
 */
final class RedisRecordCodec {

    /** 编解码器使用的无状态 JSON mapper。 */
    private final ObjectMapper mapper;

    /** 创建 Redis 记录编解码器。 */
    RedisRecordCodec(ObjectMapper mapper) {
        this.mapper = mapper.copy().enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
    }

    /** 将策略文档编码为 Redis hash value。 */
    String document(StoredRoutePolicyDocument value) {
        ObjectNode node = mapper.createObjectNode();
        node.put("version", value.version());
        node.put("checksum", value.checksum());
        node.put("rawJson", value.rawJson());
        return write(node);
    }

    /** 从 Redis hash value 恢复并完整校验策略文档。 */
    StoredRoutePolicyDocument document(String value) {
        try {
            JsonNode node = mapper.readTree(value);
            return new StoredRoutePolicyDocument(
                    required(node, "version"), required(node, "checksum"), required(node, "rawJson"));
        } catch (RedisDataIntegrityException exception) {
            throw exception;
        } catch (Exception exception) {
            throw new RedisDataIntegrityException("stored policy record is damaged", exception);
        }
    }

    /** 将提交回执编码为 Redis hash value。 */
    String receipt(SnapshotCommitReceipt value) {
        try {
            ObjectNode node = mapper.createObjectNode();
            node.put("reference", value.reference().value());
            node.put("outcome", value.outcome().name());
            node.put("revision", value.revision());
            node.put("committedAt", value.committedAt().toEpochMilli());
            node.set("finalDocument", mapper.readTree(document(value.finalDocument())));
            return write(node);
        } catch (JsonProcessingException exception) {
            throw new RedisDataIntegrityException("commit receipt cannot be encoded", exception);
        }
    }

    /** 从 Redis hash value 恢复提交回执。 */
    SnapshotCommitReceipt receipt(String value) {
        try {
            JsonNode node = mapper.readTree(value);
            StoredRoutePolicyDocument document = JsonIntegrityVerifier.verify(
                    document(mapper.writeValueAsString(node.required("finalDocument"))));
            return new SnapshotCommitReceipt(
                    new ActivationCommitReference(required(node, "reference")),
                    SnapshotCommitOutcome.valueOf(required(node, "outcome")),
                    positiveInteger(node, "revision"), document,
                    Instant.ofEpochMilli(epochMillis(node, "committedAt")));
        } catch (RedisDataIntegrityException exception) {
            throw exception;
        } catch (Exception exception) {
            throw new RedisDataIntegrityException("commit receipt is damaged", exception);
        }
    }

    /** 将幂等完成结果编码为不含原始候选的摘要。 */
    String activationResult(StoredActivationResult value) {
        ObjectNode node = mapper.createObjectNode();
        node.put("outcome", value.outcome());
        node.put("version", value.version());
        node.put("checksum", value.checksum());
        value.revision().ifPresent(revision -> node.put("revision", revision));
        value.reference().ifPresent(reference -> node.put("reference", reference.value()));
        node.put("decisionCode", value.decisionCode());
        node.put("completedAt", value.completedAt().toString());
        return write(node);
    }

    /** 从幂等记录恢复终态摘要。 */
    StoredActivationResult activationResult(JsonNode node) {
        try {
            JsonNode revision = node.get("revision");
            JsonNode reference = node.get("reference");
            return new StoredActivationResult(
                    required(node, "outcome"), nullable(node, "version"), nullable(node, "checksum"),
                    revision == null || revision.isNull()
                            ? Optional.empty() : Optional.of(positiveInteger(node, "revision")),
                    reference == null || reference.isNull()
                            ? Optional.empty() : Optional.of(new ActivationCommitReference(required(node, "reference"))),
                    required(node, "decisionCode"), Instant.parse(required(node, "completedAt")));
        } catch (Exception exception) {
            throw new RedisDataIntegrityException("activation result is damaged", exception);
        }
    }

    /** 从脚本返回 JSON 中读取策略文档。 */
    StoredRoutePolicyDocument scriptDocument(JsonNode node) {
        return JsonIntegrityVerifier.verify(document(write(node)));
    }

    /** 从脚本返回 JSON 中读取 receipt。 */
    SnapshotCommitReceipt scriptReceipt(JsonNode node) {
        return receipt(write(node));
    }

    /** 生成脚本返回的完成摘要载荷。 */
    JsonNode readTree(String value) {
        try {
            return mapper.readTree(value);
        } catch (Exception exception) {
            throw new RedisDataIntegrityException("Redis script response is damaged", exception);
        }
    }

    /** 读取幂等脚本中的 token，避免调用方自行生成 fencing token。 */
    ActivationClaimToken claimToken(JsonNode node) {
        return new ActivationClaimToken(required(node, "token"));
    }

    /** 读取幂等脚本中的 fingerprint 字段。 */
    ActivationOperationFingerprint fingerprint(JsonNode node) {
        return new ActivationOperationFingerprint(required(node, "fingerprint"));
    }

    /**
     * 严格读取 epoch-millis 整数；文本、小数、缺失、负数和超出 long 的值都视为损坏。
     */
    long epochMillis(JsonNode node, String field) {
        JsonNode value = node.get(field);
        if (value == null || !value.isIntegralNumber() || !value.canConvertToLong()) {
            throw new RedisDataIntegrityException("Redis record field is not an integer epoch-millis: " + field);
        }
        long millis = value.longValue();
        if (millis < 0) {
            throw new RedisDataIntegrityException("Redis record epoch-millis is negative: " + field);
        }
        return millis;
    }

    /** 读取必须为正且可精确表示为 long 的 JSON 整数。 */
    private static long positiveInteger(JsonNode node, String field) {
        JsonNode value = node.get(field);
        if (value == null || !value.isIntegralNumber() || !value.canConvertToLong() || value.longValue() <= 0) {
            throw new RedisDataIntegrityException("Redis record field is not a positive integer: " + field);
        }
        return value.longValue();
    }

    /** 读取安全 JSON 字符串字段。 */
    private static String required(JsonNode node, String field) {
        JsonNode value = node.get(field);
        if (value == null || !value.isTextual() || value.textValue().isBlank()) {
            throw new RedisDataIntegrityException("Redis record field is missing: " + field);
        }
        return value.textValue();
    }

    /** 读取可选文本字段；显式 null 代表应用端的 Optional.empty/null。 */
    private static String nullable(JsonNode node, String field) {
        JsonNode value = node.get(field);
        return value == null || value.isNull() ? null : required(node, field);
    }

    /** 统一将树编码为 JSON。 */
    private String write(JsonNode node) {
        try {
            return mapper.writeValueAsString(node);
        } catch (Exception exception) {
            throw new RedisDataIntegrityException("Redis record cannot be encoded", exception);
        }
    }
}
