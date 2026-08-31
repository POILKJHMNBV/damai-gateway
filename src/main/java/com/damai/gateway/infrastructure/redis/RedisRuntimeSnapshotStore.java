package com.damai.gateway.infrastructure.redis;

import com.damai.gateway.application.port.out.ActivationCommitReceiptPolicy;
import com.damai.gateway.application.port.out.ActivationCommitReference;
import com.damai.gateway.application.port.out.RevisionedActiveSnapshot;
import com.damai.gateway.application.port.out.RuntimeSnapshotStore;
import com.damai.gateway.application.port.out.SnapshotCommitOutcome;
import com.damai.gateway.application.port.out.SnapshotCommitReceipt;
import com.damai.gateway.application.port.out.SnapshotCommitResult;
import com.damai.gateway.application.port.out.StoredRoutePolicyDocument;
import com.damai.gateway.domain.DomainValidation;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.data.redis.core.ReactiveHashOperations;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;

/**
 * Redis 权威运行时快照存储 adapter。
 *
 * <p>每次发布/回滚通过一个 Lua 脚本同时更新 state、history 和 receipt，脚本本身是唯一
 * 线性化点。Java 层仅进行端口值编码、损坏检测和有限的乐观并发重试，不重新执行 T025 的
 * schema、语义、SemVer admission 或运行时 AtomicReference 切换。</p>
 */
public final class RedisRuntimeSnapshotStore implements RuntimeSnapshotStore {

    /** Redis 脚本返回的提交结果类型。 */
    private static final RedisScript<String> COMMIT_SCRIPT = RedisScript.of("""
            local state = KEYS[1]
            local history = KEYS[2]
            local historyIndex = KEYS[3]
            local receipts = KEYS[4]
            local receiptIndex = KEYS[5]
            local receiptField = ARGV[1]
            local reference = ARGV[2]
            local mode = ARGV[3]
            local action = ARGV[4]
            local version = ARGV[5]
            local checksum = ARGV[6]
            local rawJson = ARGV[7]
            local expectedRevision = ARGV[8]
            local expectedHighest = ARGV[9]
            local maxHistory = tonumber(ARGV[10])
            local receiptTtl = tonumber(ARGV[11])
            local maxReceipts = tonumber(ARGV[12])
            local nowParts = redis.call('TIME')
            local nowMillis = tonumber(nowParts[1]) * 1000 + math.floor(tonumber(nowParts[2]) / 1000)

            local expiredReceipts = redis.call('ZRANGEBYSCORE', receiptIndex, '-inf', nowMillis)
            for _, item in ipairs(expiredReceipts) do
              redis.call('HDEL', receipts, item)
              redis.call('ZREM', receiptIndex, item)
            end

            local oldReceipt = redis.call('HGET', receipts, receiptField)
            if oldReceipt then
              local oldExpiry = redis.call('ZSCORE', receiptIndex, receiptField)
              if not oldExpiry then
                return cjson.encode({code='RECEIPT_INDEX_DAMAGED'})
              end
              local decodedReceipt = cjson.decode(oldReceipt)
              if decodedReceipt.reference ~= reference
                or tonumber(decodedReceipt.expiresAt) ~= tonumber(oldExpiry)
                or tonumber(oldExpiry) <= nowMillis then
                return cjson.encode({code='RECEIPT_DAMAGED'})
              end
              return cjson.encode({code='IDEMPOTENT_RECEIPT', receipt=decodedReceipt})
            end

            local currentRevision = redis.call('HGET', state, 'revision') or '0'
            local currentHighest = redis.call('HGET', state, 'highestVersion') or ''
            if currentRevision ~= expectedRevision or currentHighest ~= expectedHighest then
              return cjson.encode({code='RETRY'})
            end

            local activeVersion = redis.call('HGET', state, 'activeVersion') or ''
            local activeChecksum = redis.call('HGET', state, 'activeChecksum') or ''
            local activeRawJson = redis.call('HGET', state, 'activeRawJson') or ''
            local activeCommittedAt = redis.call('HGET', state, 'activeCommittedAt') or ''
            local activeRevision = tonumber(currentRevision)

            if action == 'CONFLICT' then
              return cjson.encode({code='CONFLICT'})
            end

            if mode == 'ROLLBACK' then
              local historyField = version .. ':' .. checksum
              local retained = redis.call('HGET', history, historyField)
              if not retained then
                return cjson.encode({code='ROLLBACK_HISTORY_MISSING'})
              end
              local retainedDocument = cjson.decode(retained)
              if retainedDocument.version ~= version or retainedDocument.checksum ~= checksum
                or retainedDocument.rawJson ~= rawJson then
                return cjson.encode({code='ROLLBACK_HISTORY_MISMATCH'})
              end
            end

            local commitOutcome = 'COMMITTED'
            if action == 'IDEMPOTENT' then
              commitOutcome = 'IDEMPOTENT'
            else
              if redis.call('HLEN', receipts) >= maxReceipts then
                return cjson.encode({code='CAPACITY'})
              end
              local nextRevision = activeRevision + 1
              local timeText = tostring(nowMillis)
              activeRevision = nextRevision
              activeVersion = version
              activeChecksum = checksum
              activeRawJson = rawJson
              activeCommittedAt = timeText
              redis.call('HSET', state,
                'revision', tostring(nextRevision),
                'activeVersion', version, 'activeChecksum', checksum,
                'activeRawJson', rawJson, 'activeCommittedAt', timeText,
                'lkgVersion', version, 'lkgChecksum', checksum,
                'lkgRawJson', rawJson, 'lkgCommittedAt', timeText)
              if mode == 'PUBLISH' then
                redis.call('HSET', state, 'highestVersion', version)
                local historyField = version .. ':' .. checksum
                redis.call('HSET', history, historyField,
                  cjson.encode({version=version, checksum=checksum, rawJson=rawJson}))
                redis.call('ZADD', historyIndex, nextRevision, historyField)
                local historySize = redis.call('ZCARD', historyIndex)
                if historySize > maxHistory then
                  local evicted = redis.call('ZRANGE', historyIndex, 0, historySize - maxHistory - 1)
                  for _, item in ipairs(evicted) do
                    redis.call('HDEL', history, item)
                    redis.call('ZREM', historyIndex, item)
                  end
                end
              end
            end

            local receiptRevision = activeRevision
            local receiptVersion = activeVersion
            local receiptChecksum = activeChecksum
            local receiptRawJson = activeRawJson
            local receiptCommittedAt = tonumber(activeCommittedAt)
            if not receiptCommittedAt or receiptCommittedAt < 0 then
              return cjson.encode({code='STATE_DAMAGED'})
            end
            local receiptExpiresAt = nowMillis + receiptTtl
            local receipt = {
              reference=reference, outcome=commitOutcome, revision=receiptRevision,
              finalDocument={version=receiptVersion, checksum=receiptChecksum, rawJson=receiptRawJson},
              committedAt=receiptCommittedAt, expiresAt=receiptExpiresAt,
              ttlMillis=receiptTtl, maxEntries=maxReceipts}
            if redis.call('HLEN', receipts) >= maxReceipts then
              return cjson.encode({code='CAPACITY'})
            end
            redis.call('HSET', receipts, receiptField, cjson.encode(receipt))
            redis.call('ZADD', receiptIndex, receiptExpiresAt, receiptField)
            local active = {
              revision=activeRevision, version=activeVersion, checksum=activeChecksum,
              rawJson=activeRawJson, committedAt=activeCommittedAt}
            active.committedAt = receiptCommittedAt
            return cjson.encode({code=commitOutcome, active=active, receipt=receipt})
            """, String.class);

    /** 以 Redis TIME 和 expiry index 原子读取并清理逻辑过期回执。 */
    private static final RedisScript<String> LOAD_RECEIPT_SCRIPT = RedisScript.of("""
            local receipts = KEYS[1]
            local receiptIndex = KEYS[2]
            local field = ARGV[1]
            local nowParts = redis.call('TIME')
            local nowMillis = tonumber(nowParts[1]) * 1000 + math.floor(tonumber(nowParts[2]) / 1000)
            local value = redis.call('HGET', receipts, field)
            local expiry = redis.call('ZSCORE', receiptIndex, field)
            if not value and not expiry then
              return cjson.encode({code='MISSING'})
            end
            if value and not expiry then
              return cjson.encode({code='INDEX_DAMAGED'})
            end
            if expiry and tonumber(expiry) <= nowMillis then
              redis.call('HDEL', receipts, field)
              redis.call('ZREM', receiptIndex, field)
              return cjson.encode({code='EXPIRED'})
            end
            if not value then
              redis.call('ZREM', receiptIndex, field)
              return cjson.encode({code='RECEIPT_DAMAGED'})
            end
            local receipt = cjson.decode(value)
            if tonumber(receipt.expiresAt) ~= tonumber(expiry) then
              return cjson.encode({code='INDEX_DAMAGED'})
            end
            return cjson.encode({code='FOUND', receipt=receipt})
            """, String.class);

    /** Redis state hash 的字段名。 */
    private static final String REVISION = "revision";
    /** 最多允许的历史条目，防止配置错误造成无界 Redis 状态。 */
    private static final int MAX_HISTORY_ENTRIES = 100_000;

    /** Redis 响应式字符串模板。 */
    private final ReactiveStringRedisTemplate redis;
    /** 只用于 Redis envelope 的显式编解码。 */
    private final RedisRecordCodec codec;
    /** 独立的本地启动镜像。 */
    private final IntegrityCheckedLkgMirror mirror;
    /** Redis key 命名空间。 */
    private final String prefix;
    /** 脚本冲突的有限重试次数。 */
    private final int maxRetries;

    /**
     * 创建 Redis 运行时快照 adapter。
     *
     * @param redis 响应式 Redis 字符串模板
     * @param mapper 仅用于 envelope 编解码的 JSON mapper
     * @param properties 有界 key、镜像和重试配置
     */
    public RedisRuntimeSnapshotStore(ReactiveStringRedisTemplate redis, ObjectMapper mapper,
                                     RedisRuntimeStoreProperties properties) {
        this.redis = Objects.requireNonNull(redis, "redis must not be null");
        this.codec = new RedisRecordCodec(Objects.requireNonNull(mapper, "mapper must not be null"));
        Objects.requireNonNull(properties, "properties must not be null");
        if (properties.getKeyPrefix() == null || !properties.getKeyPrefix().matches("[A-Za-z0-9:_-]{3,128}")) {
            throw new IllegalArgumentException("keyPrefix must be safe and bounded");
        }
        if (properties.getMaxCommitRetries() < 1 || properties.getMaxCommitRetries() > 10) {
            throw new IllegalArgumentException("maxCommitRetries must be between 1 and 10");
        }
        this.prefix = properties.getKeyPrefix();
        this.maxRetries = properties.getMaxCommitRetries();
        this.mirror = new IntegrityCheckedLkgMirror(mapper, properties.getLkgMirrorPath());
    }

    /** 读取 Redis LKG；Redis 整体不可用时才尝试独立本地镜像。 */
    @Override
    public CompletionStage<Optional<RevisionedActiveSnapshot>> loadLastKnownGood() {
        CompletionStage<Optional<RevisionedActiveSnapshot>> redisLoad = readState().thenCompose(state -> {
            if (state.active() != null) {
                return CompletableFuture.completedFuture(Optional.of(state.active()));
            }
            return CompletableFuture.completedFuture(Optional.empty());
        });
        return redisLoad.handle((value, failure) -> {
            if (failure == null) {
                return CompletableFuture.completedFuture(value);
            }
            Throwable cause = failure instanceof java.util.concurrent.CompletionException completion
                    && completion.getCause() != null ? completion.getCause() : failure;
            // Redis 可用但数据损坏时必须暴露完整性故障，不能用旧镜像掩盖损坏；只有连接类失败才走灾备。
            if (cause instanceof RedisDataIntegrityException) {
                return CompletableFuture.<Optional<RevisionedActiveSnapshot>>failedFuture(cause);
            }
            return mirror.load();
        }).thenCompose(stage -> stage);
    }

    /** 精确读取 version+checksum 历史，并验证原始 JSON 的完整性。 */
    @Override
    public CompletionStage<Optional<StoredRoutePolicyDocument>> loadHistoricalSnapshot(String version, String checksum) {
        version = DomainValidation.policyVersion(version);
        checksum = DomainValidation.sha256Checksum(checksum);
        String field = version + ":" + checksum;
        return redis.opsForHash().get(historyKey(), field).toFuture()
                .thenApply(value -> value == null ? Optional.empty()
                        : Optional.of(JsonIntegrityVerifier.verify(codec.document((String) value))));
    }

    /** 以一次有界脚本提交正常发布。 */
    @Override
    public CompletionStage<SnapshotCommitResult> commitPublication(ActivationCommitReference reference,
                                                                    StoredRoutePolicyDocument document,
                                                                    int maxHistoryEntries,
                                                                    ActivationCommitReceiptPolicy receiptPolicy) {
        validateCommitArguments(reference, document, receiptPolicy);
        if (maxHistoryEntries < 1 || maxHistoryEntries > MAX_HISTORY_ENTRIES) {
            return CompletableFuture.failedFuture(new IllegalArgumentException("maxHistoryEntries is out of bounds"));
        }
        JsonIntegrityVerifier.verify(document);
        return commit(reference, document, "PUBLISH", maxHistoryEntries, receiptPolicy, 0);
    }

    /** 以一次有界脚本提交显式回滚；不写入最高版本水位。 */
    @Override
    public CompletionStage<SnapshotCommitResult> commitRollback(ActivationCommitReference reference,
                                                                 StoredRoutePolicyDocument document,
                                                                 ActivationCommitReceiptPolicy receiptPolicy) {
        validateCommitArguments(reference, document, receiptPolicy);
        JsonIntegrityVerifier.verify(document);
        return commit(reference, document, "ROLLBACK", 0, receiptPolicy, 0);
    }

    /** 以不透明引用读取原提交回执，不依赖当前 active。 */
    @Override
    public CompletionStage<Optional<SnapshotCommitReceipt>> loadCommitReceipt(ActivationCommitReference reference) {
        Objects.requireNonNull(reference, "reference must not be null");
        return redis.execute(LOAD_RECEIPT_SCRIPT, List.of(receiptKey(), receiptIndexKey()),
                        List.of(digest(reference.value())))
                .single().toFuture().thenApply(response -> receiptLoadResult((String) response, reference));
    }

    /** 读取 Redis 权威的最高已接受版本。 */
    @Override
    public CompletionStage<Optional<String>> loadHighestAcceptedVersion() {
        return readState().thenApply(state -> Optional.ofNullable(state.highestVersion()));
    }

    /**
     * 读取提交前状态并由 Lua 校验 revision/highest 的乐观 CAS；争用重试次数严格有限。
     */
    private CompletionStage<SnapshotCommitResult> commit(ActivationCommitReference reference,
                                                          StoredRoutePolicyDocument document,
                                                          String mode, int maxHistoryEntries,
                                                          ActivationCommitReceiptPolicy receiptPolicy, int attempt) {
        CompletionStage<Boolean> history = "ROLLBACK".equals(mode)
                ? CompletableFuture.completedFuture(false) : historyExists(document);
        return readState().thenCompose(state -> history.thenCompose(historyExists -> {
            String action = actionFor(state, document, mode, historyExists);
            List<String> keys = List.of(stateKey(), historyKey(), historyIndexKey(), receiptKey(), receiptIndexKey());
            List<String> args = List.of(
                    digest(reference.value()), reference.value(), mode, action, document.version(), document.checksum(),
                    document.rawJson(),
                    Long.toString(state.revision()), state.highestVersion() == null ? "" : state.highestVersion(),
                    Integer.toString(maxHistoryEntries), Long.toString(receiptPolicy.receiptTtl().toMillis()),
                    Integer.toString(receiptPolicy.maxEntries()));
            return redis.execute(COMMIT_SCRIPT, keys, args)
                    .single()
                    .toFuture()
                    .thenCompose(response -> applyCommitResponse((String) response, reference, document, mode,
                            maxHistoryEntries, receiptPolicy, attempt));
        }));
    }

    /** 根据脚本结果区分提交、幂等、冲突、容量和有限重试。 */
    private CompletionStage<SnapshotCommitResult> applyCommitResponse(String response,
                                                                       ActivationCommitReference reference,
                                                                       StoredRoutePolicyDocument document,
                                                                       String mode, int maxHistoryEntries,
                                                                       ActivationCommitReceiptPolicy receiptPolicy,
                                                                       int attempt) {
        JsonNode node = codec.readTree(response);
        String code = text(node, "code");
        if ("RETRY".equals(code) && attempt + 1 < maxRetries) {
            return commit(reference, document, mode, maxHistoryEntries, receiptPolicy, attempt + 1);
        }
        if ("RETRY".equals(code)) {
            return CompletableFuture.failedFuture(new IllegalStateException("Redis commit contention exceeded bound"));
        }
        if ("CAPACITY".equals(code)) {
            return CompletableFuture.failedFuture(new RedisCapacityException("runtime receipt capacity exhausted"));
        }
        if ("CONFLICT".equals(code)) {
            return CompletableFuture.completedFuture(SnapshotCommitResult.conflict());
        }
        if ("ROLLBACK_HISTORY_MISSING".equals(code) || "ROLLBACK_HISTORY_MISMATCH".equals(code)) {
            return CompletableFuture.failedFuture(new RedisDataIntegrityException(
                    "rollback document is not an exact retained history record"));
        }
        if ("RECEIPT_INDEX_DAMAGED".equals(code) || "RECEIPT_DAMAGED".equals(code)
                || "STATE_DAMAGED".equals(code)) {
            return CompletableFuture.failedFuture(new RedisDataIntegrityException(
                    "Redis runtime commit state is damaged"));
        }
        JsonNode receiptNode = node.get("receipt");
        if (receiptNode == null) {
            throw new RedisDataIntegrityException("successful Redis commit omitted receipt");
        }
        SnapshotCommitReceipt receipt = codec.scriptReceipt(receiptNode);
        if (!reference.value().equals(receipt.reference().value())) {
            throw new RedisDataIntegrityException("Redis receipt reference mismatch");
        }
        if ("IDEMPOTENT_RECEIPT".equals(code)) {
            return CompletableFuture.completedFuture(SnapshotCommitResult.idempotent(
                    new RevisionedActiveSnapshot(receipt.revision(), receipt.finalDocument(), receipt.committedAt())));
        }
        if (!"COMMITTED".equals(code) && !"IDEMPOTENT".equals(code)) {
            throw new RedisDataIntegrityException("unknown Redis commit result");
        }
        JsonNode activeNode = node.get("active");
        if (activeNode == null) {
            throw new RedisDataIntegrityException("successful Redis commit omitted active snapshot");
        }
        RevisionedActiveSnapshot active = new RevisionedActiveSnapshot(
                positiveInteger(activeNode, "revision"), codec.scriptDocument(
                        object(activeNode, "version", "checksum", "rawJson")),
                Instant.ofEpochMilli(codec.epochMillis(activeNode, "committedAt")));
        CompletionStage<SnapshotCommitResult> result = "IDEMPOTENT".equals(code)
                ? CompletableFuture.completedFuture(SnapshotCommitResult.idempotent(active))
                : CompletableFuture.completedFuture(SnapshotCommitResult.committed(active));
        // 镜像写失败不能改变 Redis 已提交事实；后续可由 Redis receipt 对账恢复。
        return mirror.write(active).exceptionally(ignored -> null).thenCompose(ignored -> result);
    }

    /** 读取 state hash 并把有 active 的记录做严格完整性验证。 */
    private CompletionStage<RedisState> readState() {
        ReactiveHashOperations<String, String, String> hash = redis.opsForHash();
        return hash.entries(stateKey()).collectMap(Map.Entry::getKey, Map.Entry::getValue)
                .toFuture().thenApply(this::state);
    }

    /** 判断目标文档是否已经保留在精确历史中。 */
    private CompletionStage<Boolean> historyExists(StoredRoutePolicyDocument document) {
        return redis.opsForHash().get(historyKey(), document.version() + ":" + document.checksum()).toFuture()
                .thenApply(value -> {
                    if (value == null) {
                        return false;
                    }
                    StoredRoutePolicyDocument existing = JsonIntegrityVerifier.verify(codec.document((String) value));
                    return existing.equals(document);
                });
    }

    /** 在脚本 CAS 之前只作存储安全判定，不复制应用层完整准入流程。 */
    private static String actionFor(RedisState state, StoredRoutePolicyDocument document,
                                   String mode, boolean historyExists) {
        if ("ROLLBACK".equals(mode)) {
            return state.active() != null && state.active().activeDocument().equals(document)
                    ? "IDEMPOTENT" : "COMMIT";
        }
        if (state.highestVersion() != null) {
            int comparison = DomainValidation.comparePolicyVersions(document.version(), state.highestVersion());
            if (comparison < 0 || (comparison == 0 && !historyExists)) {
                return "CONFLICT";
            }
            if (comparison == 0) {
                return "IDEMPOTENT";
            }
        }
        return "COMMIT";
    }

    /** 把 state hash 转为带完整性检查的只读值。 */
    private RedisState state(Map<String, String> values) {
        if (values.isEmpty()) {
            return new RedisState(0, null, null);
        }
        try {
            long revision = Long.parseLong(required(values, REVISION));
            if (revision <= 0) {
                throw new RedisDataIntegrityException("Redis revision is not positive");
            }
            StoredRoutePolicyDocument active = new StoredRoutePolicyDocument(
                    required(values, "activeVersion"), required(values, "activeChecksum"), required(values, "activeRawJson"));
            JsonIntegrityVerifier.verify(active);
            Instant committedAt = Instant.ofEpochMilli(epochMillis(required(values, "activeCommittedAt")));
            RevisionedActiveSnapshot snapshot = new RevisionedActiveSnapshot(revision, active, committedAt);
            if (!active.version().equals(required(values, "lkgVersion"))
                    || !active.checksum().equals(required(values, "lkgChecksum"))
                    || !active.rawJson().equals(required(values, "lkgRawJson"))
                    || !required(values, "lkgCommittedAt").equals(required(values, "activeCommittedAt"))) {
                throw new RedisDataIntegrityException("Redis active and LKG pointers diverged");
            }
            String highestVersion = values.get("highestVersion");
            if (highestVersion != null) {
                DomainValidation.policyVersion(highestVersion);
            }
            return new RedisState(revision, snapshot, highestVersion);
        } catch (RedisDataIntegrityException exception) {
            throw exception;
        } catch (Exception exception) {
            throw new RedisDataIntegrityException("Redis runtime state is damaged", exception);
        }
    }

    /** 校验提交参数并禁止空 receipt 策略。 */
    private static void validateCommitArguments(ActivationCommitReference reference,
                                                StoredRoutePolicyDocument document,
                                                ActivationCommitReceiptPolicy receiptPolicy) {
        Objects.requireNonNull(reference, "reference must not be null");
        Objects.requireNonNull(document, "document must not be null");
        Objects.requireNonNull(receiptPolicy, "receiptPolicy must not be null");
    }

    /** 从受控 hash 读取必需字段。 */
    private static String required(Map<String, String> values, String field) {
        String value = values.get(field);
        if (value == null || value.isBlank()) {
            throw new RedisDataIntegrityException("Redis state field is missing: " + field);
        }
        return value;
    }

    /** 从脚本 JSON 读取必需文本字段。 */
    private static String text(JsonNode node, String field) {
        JsonNode value = node.get(field);
        if (value == null || !value.isTextual() || value.textValue().isBlank()) {
            throw new RedisDataIntegrityException("Redis script field is missing: " + field);
        }
        return value.textValue();
    }

    /** 严格解析 Redis hash 中的非负十进制 epoch-millis。 */
    private static long epochMillis(String value) {
        if (!value.matches("0|[1-9][0-9]*")) {
            throw new RedisDataIntegrityException("Redis epoch-millis is not a non-negative integer");
        }
        try {
            return Long.parseLong(value);
        } catch (NumberFormatException exception) {
            throw new RedisDataIntegrityException("Redis epoch-millis overflows long", exception);
        }
    }

    /** 从脚本载荷读取严格正整数 revision。 */
    private static long positiveInteger(JsonNode node, String field) {
        JsonNode value = node.get(field);
        if (value == null || !value.isIntegralNumber() || !value.canConvertToLong() || value.longValue() <= 0) {
            throw new RedisDataIntegrityException("Redis script field is not a positive integer: " + field);
        }
        return value.longValue();
    }

    /** 解析原子回执查询结果，并验证逻辑 reference 没有被 Redis field digest 替代。 */
    private Optional<SnapshotCommitReceipt> receiptLoadResult(String response,
                                                               ActivationCommitReference reference) {
        JsonNode node = codec.readTree(response);
        String code = text(node, "code");
        if ("MISSING".equals(code) || "EXPIRED".equals(code)) {
            return Optional.empty();
        }
        if (!"FOUND".equals(code)) {
            throw new RedisDataIntegrityException("Redis receipt or expiry index is damaged");
        }
        SnapshotCommitReceipt receipt = codec.scriptReceipt(node.required("receipt"));
        if (!reference.equals(receipt.reference())) {
            throw new RedisDataIntegrityException("Redis receipt reference mismatch");
        }
        return Optional.of(receipt);
    }

    /** 复制 active 节点为 document envelope，避免改变脚本返回树。 */
    private static JsonNode object(JsonNode node, String... fields) {
        com.fasterxml.jackson.databind.node.ObjectNode copy = new ObjectMapper().createObjectNode();
        for (String field : fields) {
            copy.set(field, node.get(field));
        }
        return copy;
    }

    /** 生成安全的 hash field digest，客户端 key 不直接进入 Redis key。 */
    private static String digest(String value) {
        return JsonIntegrityVerifier.sha256(value.getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    /** Redis state key。 */
    private String stateKey() { return prefix + ":state"; }
    /** Redis history value hash key。 */
    private String historyKey() { return prefix + ":history"; }
    /** Redis history retention sorted set key。 */
    private String historyIndexKey() { return prefix + ":history:index"; }
    /** Redis receipt value hash key。 */
    private String receiptKey() { return prefix + ":receipts"; }
    /** Redis receipt expiry sorted set key。 */
    private String receiptIndexKey() { return prefix + ":receipts:index"; }

    /** Redis state 的有界只读解析结果。 */
    private record RedisState(long revision, RevisionedActiveSnapshot active, String highestVersion) {}
}
