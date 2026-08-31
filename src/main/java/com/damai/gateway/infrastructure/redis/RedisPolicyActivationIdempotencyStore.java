package com.damai.gateway.infrastructure.redis;

import com.damai.gateway.application.port.out.ActivationClaimResult;
import com.damai.gateway.application.port.out.ActivationClaimStatus;
import com.damai.gateway.application.port.out.ActivationClaimToken;
import com.damai.gateway.application.port.out.ActivationCommitReference;
import com.damai.gateway.application.port.out.ActivationIdempotencyKey;
import com.damai.gateway.application.port.out.ActivationIdempotencyPolicy;
import com.damai.gateway.application.port.out.ActivationOperationFingerprint;
import com.damai.gateway.application.port.out.PolicyActivationIdempotencyStore;
import com.damai.gateway.application.port.out.StoredActivationResult;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;

/**
 * Redis 权威激活幂等 adapter。
 *
 * <p>claim、complete、release 都由单个 Lua 脚本原子完成；幂等键只以摘要作为 Redis field，
 * fencing token 由 Redis INCR 生成。过期清理和容量判断在同一脚本内执行，旧 owner 无法覆盖
 * 后继租约。该类不包含 T025 的操作编排。</p>
 */
public final class RedisPolicyActivationIdempotencyStore implements PolicyActivationIdempotencyStore {

    /** 原子 claim/reclaim 脚本。 */
    private static final RedisScript<String> CLAIM_SCRIPT = RedisScript.of("""
            local entries = KEYS[1]
            local expiry = KEYS[2]
            local sequence = KEYS[3]
            local field = ARGV[1]
            local fingerprint = ARGV[2]
            local lease = tonumber(ARGV[3])
            local capacity = tonumber(ARGV[4])
            local nowParts = redis.call('TIME')
            local nowMillis = tonumber(nowParts[1]) * 1000 + math.floor(tonumber(nowParts[2]) / 1000)
            local expired = redis.call('ZRANGEBYSCORE', expiry, '-inf', nowMillis)
            for _, item in ipairs(expired) do
              redis.call('HDEL', entries, item)
              redis.call('ZREM', expiry, item)
            end
            local existing = redis.call('HGET', entries, field)
            if existing then
              local record = cjson.decode(existing)
              if record.fingerprint ~= fingerprint then
                return cjson.encode({status='CONFLICT'})
              end
              if record.result ~= cjson.null then
                return cjson.encode({status='COMPLETED', result=record.result})
              end
              if tonumber(record.expiresAt) > nowMillis then
                return cjson.encode({status='IN_PROGRESS'})
              end
            elseif redis.call('HLEN', entries) >= capacity then
              return cjson.encode({status='CAPACITY'})
            end
            local nextSequence = redis.call('INCR', sequence)
            local token = string.format('claim-token-%08d', nextSequence)
            local record = {fingerprint=fingerprint, token=token, result=cjson.null,
              expiresAt=nowMillis + lease}
            redis.call('HSET', entries, field, cjson.encode(record))
            redis.call('ZADD', expiry, nowMillis + lease, field)
            return cjson.encode({status='CLAIMED', token=token})
            """, String.class);

    /** 原子完成脚本，严格比较 fingerprint 与 fencing token。 */
    private static final RedisScript<String> COMPLETE_SCRIPT = RedisScript.of("""
            local entries = KEYS[1]
            local expiry = KEYS[2]
            local receipts = KEYS[3]
            local receiptIndex = KEYS[4]
            local field = ARGV[1]
            local fingerprint = ARGV[2]
            local token = ARGV[3]
            local resultJson = ARGV[4]
            local ttl = tonumber(ARGV[5])
            local receiptField = ARGV[6]
            local suppliedReference = ARGV[7]
            local nowParts = redis.call('TIME')
            local nowMillis = tonumber(nowParts[1]) * 1000 + math.floor(tonumber(nowParts[2]) / 1000)
            local value = redis.call('HGET', entries, field)
            if not value then return 'REJECTED' end
            local record = cjson.decode(value)
            if record.fingerprint ~= fingerprint or record.token ~= token or record.result ~= cjson.null
              or tonumber(record.expiresAt) <= nowMillis then
              return 'REJECTED'
            end
            local result = cjson.decode(resultJson)
            local completionExpiresAt = nowMillis + ttl
            if result.reference then
              if result.reference ~= suppliedReference or receiptField == '' then
                return 'REFERENCE_REJECTED'
              end
              local receiptJson = redis.call('HGET', receipts, receiptField)
              local receiptExpiresAt = redis.call('ZSCORE', receiptIndex, receiptField)
              if not receiptJson or not receiptExpiresAt or tonumber(receiptExpiresAt) <= nowMillis then
                return 'RECEIPT_REJECTED'
              end
              local receipt = cjson.decode(receiptJson)
              local receiptTtl = tonumber(receipt.ttlMillis)
              local receiptCapacity = tonumber(receipt.maxEntries)
              if receipt.reference ~= suppliedReference
                or tonumber(receipt.expiresAt) ~= tonumber(receiptExpiresAt)
                or not receiptTtl or receiptTtl <= 0 or receiptTtl % 1 ~= 0
                or not receiptCapacity or receiptCapacity <= 0 or receiptCapacity % 1 ~= 0
                or redis.call('HLEN', receipts) > receiptCapacity
                or ttl > receiptTtl
                or type(receipt.revision) ~= 'number' or receipt.revision % 1 ~= 0
                or type(receipt.committedAt) ~= 'number' or receipt.committedAt % 1 ~= 0
                or receipt.committedAt < 0
                or not receipt.finalDocument
                or receipt.finalDocument.version ~= result.version
                or receipt.finalDocument.checksum ~= result.checksum
                or receipt.revision ~= result.revision then
                return 'RECEIPT_REJECTED'
              end
              if completionExpiresAt > nowMillis + receiptTtl then
                return 'RECEIPT_COVERAGE_REJECTED'
              end
              if tonumber(receiptExpiresAt) < completionExpiresAt then
                receipt.expiresAt = completionExpiresAt
                redis.call('HSET', receipts, receiptField, cjson.encode(receipt))
                redis.call('ZADD', receiptIndex, completionExpiresAt, receiptField)
              end
            elseif suppliedReference ~= '' or receiptField ~= '' then
              return 'REFERENCE_REJECTED'
            end
            record.result = result
            record.expiresAt = completionExpiresAt
            redis.call('HSET', entries, field, cjson.encode(record))
            redis.call('ZADD', expiry, record.expiresAt, field)
            return 'OK'
            """, String.class);

    /** 原子释放脚本，旧 token 或租约失效时拒绝删除。 */
    private static final RedisScript<String> RELEASE_SCRIPT = RedisScript.of("""
            local entries = KEYS[1]
            local expiry = KEYS[2]
            local field = ARGV[1]
            local fingerprint = ARGV[2]
            local token = ARGV[3]
            local value = redis.call('HGET', entries, field)
            if not value then return 'REJECTED' end
            local record = cjson.decode(value)
            if record.fingerprint ~= fingerprint or record.token ~= token or record.result ~= cjson.null then
              return 'REJECTED'
            end
            redis.call('HDEL', entries, field)
            redis.call('ZREM', expiry, field)
            return 'OK'
            """, String.class);

    /** Redis value 编解码器。 */
    private final RedisRecordCodec codec;
    /** 响应式 Redis 字符串模板。 */
    private final ReactiveStringRedisTemplate redis;
    /** Redis key 命名空间。 */
    private final String prefix;

    /** 创建 Redis 幂等 adapter。 */
    public RedisPolicyActivationIdempotencyStore(ReactiveStringRedisTemplate redis, ObjectMapper mapper,
                                                 RedisRuntimeStoreProperties properties) {
        this.redis = Objects.requireNonNull(redis, "redis must not be null");
        this.codec = new RedisRecordCodec(Objects.requireNonNull(mapper, "mapper must not be null"));
        Objects.requireNonNull(properties, "properties must not be null");
        this.prefix = properties.getKeyPrefix();
    }

    /** 原子 claim 并在 lease 到期后生成新的 fencing token。 */
    @Override
    public CompletionStage<ActivationClaimResult> claim(ActivationIdempotencyKey key,
                                                         ActivationOperationFingerprint fingerprint,
                                                         ActivationIdempotencyPolicy policy) {
        Objects.requireNonNull(key, "key must not be null");
        Objects.requireNonNull(fingerprint, "fingerprint must not be null");
        Objects.requireNonNull(policy, "policy must not be null");
        return redis.execute(CLAIM_SCRIPT, List.of(entriesKey(), expiryKey(), sequenceKey()), List.of(
                        digest(key.value()), fingerprint.value(), Long.toString(policy.inProgressLease().toMillis()),
                        Integer.toString(policy.maxEntries())))
                .single().toFuture().thenApply(value -> claimResult((String) value));
    }

    /** 原子完成 claim，完成 TTL 从完成时刻开始且不接受旧 token。 */
    @Override
    public CompletionStage<Void> complete(ActivationIdempotencyKey key,
                                          ActivationOperationFingerprint fingerprint,
                                          ActivationClaimToken claimToken,
                                          StoredActivationResult result,
                                          ActivationIdempotencyPolicy policy) {
        Objects.requireNonNull(key, "key must not be null");
        Objects.requireNonNull(fingerprint, "fingerprint must not be null");
        Objects.requireNonNull(claimToken, "claimToken must not be null");
        Objects.requireNonNull(result, "result must not be null");
        Objects.requireNonNull(policy, "policy must not be null");
        String reference = result.reference().map(ActivationCommitReference::value).orElse("");
        String receiptField = reference.isEmpty() ? "" : digest(reference);
        return redis.execute(COMPLETE_SCRIPT,
                        List.of(entriesKey(), expiryKey(), receiptKey(), receiptIndexKey()), List.of(
                        digest(key.value()), fingerprint.value(), claimToken.value(), codec.activationResult(result),
                        Long.toString(policy.completedTtl().toMillis()), receiptField, reference))
                .single().toFuture().thenCompose(this::requireOk);
    }

    /** 原子释放未产生持久化副作用的 claim；旧 token 永远不能释放新 owner。 */
    @Override
    public CompletionStage<Void> release(ActivationIdempotencyKey key,
                                          ActivationOperationFingerprint fingerprint,
                                          ActivationClaimToken claimToken) {
        Objects.requireNonNull(key, "key must not be null");
        Objects.requireNonNull(fingerprint, "fingerprint must not be null");
        Objects.requireNonNull(claimToken, "claimToken must not be null");
        return redis.execute(RELEASE_SCRIPT, List.of(entriesKey(), expiryKey()), List.of(
                        digest(key.value()), fingerprint.value(), claimToken.value()))
                .single().toFuture().thenCompose(this::requireOk);
    }

    /** 解析 claim 脚本的有限状态载荷。 */
    private ActivationClaimResult claimResult(String response) {
        JsonNode node = codec.readTree(response);
        String status = text(node, "status");
        return switch (status) {
            case "CLAIMED" -> new ActivationClaimResult(ActivationClaimStatus.CLAIMED,
                    Optional.of(codec.claimToken(node)), Optional.empty());
            case "IN_PROGRESS" -> new ActivationClaimResult(ActivationClaimStatus.IN_PROGRESS,
                    Optional.empty(), Optional.empty());
            case "CONFLICT" -> new ActivationClaimResult(ActivationClaimStatus.CONFLICT,
                    Optional.empty(), Optional.empty());
            case "COMPLETED" -> new ActivationClaimResult(ActivationClaimStatus.COMPLETED,
                    Optional.empty(), Optional.of(codec.activationResult(node.required("result"))));
            case "CAPACITY" -> throw new RedisCapacityException("activation idempotency capacity exhausted");
            default -> throw new RedisDataIntegrityException("unknown Redis claim result");
        };
    }

    /** 把脚本拒绝转换为不暴露 token 的所有权异常。 */
    private CompletionStage<Void> requireOk(String result) {
        if (!"OK".equals(result)) {
            return CompletableFuture.failedFuture(new IllegalStateException("activation claim ownership rejected"));
        }
        return CompletableFuture.completedFuture(null);
    }

    /** 读取脚本返回的文本状态。 */
    private static String text(JsonNode node, String field) {
        JsonNode value = node.get(field);
        if (value == null || !value.isTextual() || value.textValue().isBlank()) {
            throw new RedisDataIntegrityException("Redis claim field is missing: " + field);
        }
        return value.textValue();
    }

    /** 客户端键只以 SHA-256 摘要进入 Redis，避免可控分隔符污染 namespace。 */
    private static String digest(String value) {
        return JsonIntegrityVerifier.sha256(value.getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    /** 幂等记录 hash。 */
    private String entriesKey() { return prefix + ":idempotency"; }
    /** 幂等记录过期索引。 */
    private String expiryKey() { return prefix + ":idempotency:index"; }
    /** fencing token 序列。 */
    private String sequenceKey() { return prefix + ":idempotency:token-sequence"; }
    /** 与运行时快照 adapter 共享的提交回执 hash。 */
    private String receiptKey() { return prefix + ":receipts"; }
    /** 与运行时快照 adapter 共享的提交回执过期索引。 */
    private String receiptIndexKey() { return prefix + ":receipts:index"; }
}
