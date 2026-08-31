package com.damai.gateway.infrastructure.redis;

import com.damai.gateway.application.port.out.ActivationCommitReceiptPolicy;
import com.damai.gateway.application.port.out.ActivationCommitReference;
import com.damai.gateway.application.port.out.ActivationIdempotencyKey;
import com.damai.gateway.application.port.out.ActivationIdempotencyPolicy;
import com.damai.gateway.application.port.out.ActivationOperationFingerprint;
import com.damai.gateway.application.port.out.RevisionedActiveSnapshot;
import com.damai.gateway.application.port.out.SnapshotCommitOutcome;
import com.damai.gateway.application.port.out.SnapshotCommitResult;
import com.damai.gateway.application.port.out.StoredActivationResult;
import com.damai.gateway.application.port.out.StoredRoutePolicyDocument;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.data.redis.connection.RedisPassword;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Redis 真组件证据：仅在 real-infra/Failsafe 阶段运行，并从 application-real-infra.yml
 * 读取仓库所有者的真实 Redis 连接；普通 clean verify 不执行本类，也不依赖外部 Redis。
 */
@ActiveProfiles("real-infra")
@ExtendWith(SpringExtension.class)
@ContextConfiguration(
        classes = RedisRuntimeStoreIT.RealRedisConfiguration.class,
        initializers = ConfigDataApplicationContextInitializer.class)
@TestPropertySource(properties = {
        "spring.cloud.nacos.config.enabled=false",
        "spring.cloud.nacos.discovery.enabled=false"
})
class RedisRuntimeStoreIT {

    /** 仅建立读取 real-infra 配置所需的最小 Spring 上下文，避免本 Redis IT 启动 Nacos 或 Kafka。 */
    @Configuration(proxyBeanMethods = false)
    static class RealRedisConfiguration {
    }

    @Autowired
    private Environment environment;

    @TempDir
    Path temporaryDirectory;

    private LettuceConnectionFactory connectionFactory;
    private ReactiveStringRedisTemplate redis;
    private RedisRuntimeStoreProperties properties;
    private RedisRuntimeSnapshotStore snapshotStore;
    private RedisPolicyActivationIdempotencyStore idempotencyStore;

    @BeforeEach
    void setUp() {
        RedisStandaloneConfiguration configuration = new RedisStandaloneConfiguration(
                environment.getRequiredProperty("spring.data.redis.host"),
                environment.getProperty("spring.data.redis.port", Integer.class, 6379));
        configuration.setDatabase(environment.getProperty("spring.data.redis.database", Integer.class, 0));
        String username = environment.getProperty("spring.data.redis.username");
        String password = environment.getProperty("spring.data.redis.password");
        if (username != null && !username.isBlank()) {
            configuration.setUsername(username);
        }
        if (password != null && !password.isBlank()) {
            configuration.setPassword(RedisPassword.of(password));
        }
        connectionFactory = new LettuceConnectionFactory(configuration);
        connectionFactory.afterPropertiesSet();
        redis = new ReactiveStringRedisTemplate(connectionFactory);
        properties = new RedisRuntimeStoreProperties();
        properties.setKeyPrefix("it:" + UUID.randomUUID());
        properties.setLkgMirrorPath(temporaryDirectory.resolve("runtime-lkg.json"));
        snapshotStore = new RedisRuntimeSnapshotStore(redis, new com.fasterxml.jackson.databind.ObjectMapper(), properties);
        idempotencyStore = new RedisPolicyActivationIdempotencyStore(
                redis, new com.fasterxml.jackson.databind.ObjectMapper(), properties);
    }

    @AfterEach
    void tearDown() {
        if (connectionFactory != null) {
            // 每个测试仅删除本次 UUID 前缀下的数据，绝不清空或触碰共享 Redis 的其他 key。
            await(redis.keys(properties.getKeyPrefix() + ":*")
                    .flatMap(redis::delete)
                    .then()
                    .toFuture());
            connectionFactory.destroy();
        }
    }

    @Test
    void concurrentPublishersShareOneStrictRevisionAndReceiptFacts() {
        StoredRoutePolicyDocument document = document("1.0.0", "concurrent");
        ActivationCommitReceiptPolicy receiptPolicy = new ActivationCommitReceiptPolicy(
                Duration.ofHours(2), Duration.ofHours(1), 100);
        List<SnapshotCommitResult> results = IntStream.range(0, 16).parallel()
                .mapToObj(index -> await(snapshotStore.commitPublication(
                        new ActivationCommitReference("concurrent-reference-" + String.format("%04d", index)),
                        document, 10, receiptPolicy)))
                .toList();

        assertThat(results).anyMatch(result -> result.outcome() == SnapshotCommitOutcome.COMMITTED);
        assertThat(results).allMatch(result -> result.activeSnapshot().orElseThrow().revision() == 1L);
        assertThat(await(snapshotStore.loadLastKnownGood())).isPresent();
        assertThat(await(snapshotStore.loadCommitReceipt(
                new ActivationCommitReference("concurrent-reference-0000")))).isPresent();
    }

    @Test
    void rollbackGetsNewRevisionWithoutLoweringHighestWatermarkAndReplayDoesNotAdvance() {
        ActivationCommitReceiptPolicy receiptPolicy = new ActivationCommitReceiptPolicy(
                Duration.ofHours(2), Duration.ofHours(1), 20);
        StoredRoutePolicyDocument first = document("1.0.0", "first");
        StoredRoutePolicyDocument second = document("1.1.0", "second");
        await(snapshotStore.commitPublication(new ActivationCommitReference("publish-reference-0001"),
                first, 10, receiptPolicy));
        await(snapshotStore.commitPublication(new ActivationCommitReference("publish-reference-0002"),
                second, 10, receiptPolicy));
        SnapshotCommitResult rollback = await(snapshotStore.commitRollback(
                new ActivationCommitReference("rollback-reference-0001"), first, receiptPolicy));
        SnapshotCommitResult replay = await(snapshotStore.commitRollback(
                new ActivationCommitReference("rollback-reference-0001"), first, receiptPolicy));

        assertThat(rollback.activeSnapshot().orElseThrow().revision()).isEqualTo(3L);
        assertThat(replay.outcome()).isEqualTo(SnapshotCommitOutcome.IDEMPOTENT);
        assertThat(replay.activeSnapshot().orElseThrow().revision()).isEqualTo(3L);
        assertThat(await(snapshotStore.loadHighestAcceptedVersion())).contains("1.1.0");
        assertThat(await(snapshotStore.loadLastKnownGood())).get().extracting(RevisionedActiveSnapshot::revision)
                .isEqualTo(3L);
    }

    @Test
    void committedAtIsIntegerEpochMillisAndMatchesAllThreeReadPaths() throws Exception {
        ActivationCommitReference reference = new ActivationCommitReference("time-reference-0001");
        StoredRoutePolicyDocument document = document("1.0.0", "time");
        SnapshotCommitResult committed = await(snapshotStore.commitPublication(reference, document, 10,
                new ActivationCommitReceiptPolicy(Duration.ofHours(2), Duration.ofHours(1), 20)));
        var active = committed.activeSnapshot().orElseThrow();
        var receipt = await(snapshotStore.loadCommitReceipt(reference)).orElseThrow();
        var lkg = await(snapshotStore.loadLastKnownGood()).orElseThrow();
        String receiptJson = await(redis.<String, String>opsForHash().get(
                properties.getKeyPrefix() + ":receipts", digest(reference.value())).toFuture());
        var committedAtNode = new com.fasterxml.jackson.databind.ObjectMapper()
                .readTree(receiptJson).required("committedAt");

        assertThat(committedAtNode.isIntegralNumber()).isTrue();
        assertThat(committedAtNode.canConvertToLong()).isTrue();
        assertThat(receipt.committedAt()).isEqualTo(active.committedAt());
        assertThat(lkg.committedAt()).isEqualTo(active.committedAt());
    }

    @Test
    void rollbackRejectsWhenExactHistoryIsEvictedAfterCallerPrecheck() {
        ActivationCommitReceiptPolicy receiptPolicy = new ActivationCommitReceiptPolicy(
                Duration.ofHours(2), Duration.ofHours(1), 20);
        StoredRoutePolicyDocument first = document("1.0.0", "race-first");
        StoredRoutePolicyDocument second = document("1.1.0", "race-second");
        await(snapshotStore.commitPublication(new ActivationCommitReference("race-publish-reference-0001"),
                first, 10, receiptPolicy));
        await(snapshotStore.commitPublication(new ActivationCommitReference("race-publish-reference-0002"),
                second, 10, receiptPolicy));
        assertThat(await(snapshotStore.loadHistoricalSnapshot(first.version(), first.checksum()))).contains(first);

        // 模拟 application 预查成功后，retention 在提交线性化点之前并发淘汰精确历史成员。
        await(redis.opsForHash().remove(properties.getKeyPrefix() + ":history",
                first.version() + ":" + first.checksum()).toFuture());
        assertThatThrownBy(() -> await(snapshotStore.commitRollback(
                new ActivationCommitReference("race-rollback-reference-0001"), first, receiptPolicy)))
                .hasRootCauseInstanceOf(RedisDataIntegrityException.class);
        assertThat(await(snapshotStore.loadLastKnownGood())).get()
                .extracting(snapshot -> snapshot.activeDocument().version()).isEqualTo("1.1.0");
    }

    @Test
    void completionExtendsReceiptToCoverCompletedRecordDespiteCommitTimeOffset() {
        ActivationCommitReference reference = new ActivationCommitReference("coverage-reference-0001");
        ActivationCommitReceiptPolicy receiptPolicy = new ActivationCommitReceiptPolicy(
                Duration.ofSeconds(3), Duration.ofSeconds(3), 20);
        ActivationIdempotencyPolicy idempotencyPolicy = new ActivationIdempotencyPolicy(
                Duration.ofSeconds(2), Duration.ofSeconds(3), 20);
        StoredRoutePolicyDocument document = document("1.0.0", "coverage");
        SnapshotCommitResult result = await(snapshotStore.commitPublication(reference, document, 10, receiptPolicy));
        String receiptField = digest(reference.value());
        Double originalReceiptExpiry = await(redis.opsForZSet().score(
                properties.getKeyPrefix() + ":receipts:index", receiptField).toFuture());
        waitFor(Duration.ofMillis(120));

        ActivationIdempotencyKey key = new ActivationIdempotencyKey("coverage-key-0001");
        ActivationOperationFingerprint fingerprint = new ActivationOperationFingerprint("a".repeat(64));
        var token = await(idempotencyStore.claim(key, fingerprint, idempotencyPolicy))
                .claimToken().orElseThrow();
        StoredActivationResult stored = new StoredActivationResult(
                "ACTIVATED", document.version(), document.checksum(),
                Optional.of(result.activeSnapshot().orElseThrow().revision()), Optional.of(reference),
                "POLICY_ACTIVATED", result.activeSnapshot().orElseThrow().committedAt());
        await(idempotencyStore.complete(key, fingerprint, token, stored, idempotencyPolicy));

        Double receiptExpiry = await(redis.opsForZSet().score(
                properties.getKeyPrefix() + ":receipts:index", receiptField).toFuture());
        Double completionExpiry = await(redis.opsForZSet().score(
                properties.getKeyPrefix() + ":idempotency:index", digest(key.value())).toFuture());
        assertThat(receiptExpiry).isGreaterThan(originalReceiptExpiry);
        assertThat(receiptExpiry).isGreaterThanOrEqualTo(completionExpiry);
        assertThat(await(idempotencyStore.claim(key, fingerprint, idempotencyPolicy)).completedResult())
                .get().extracting(value -> value.reference().orElseThrow()).isEqualTo(reference);
    }

    @Test
    void loadReceiptExpiresAndCleansWithoutAnyLaterCommit() {
        ActivationCommitReference reference = new ActivationCommitReference("expiry-reference-0001");
        await(snapshotStore.commitPublication(reference, document("1.0.0", "expiry"), 10,
                new ActivationCommitReceiptPolicy(Duration.ofMillis(60), Duration.ofMillis(30), 20)));
        waitFor(Duration.ofMillis(120));

        assertThat(await(snapshotStore.loadCommitReceipt(reference))).isEmpty();
        String field = digest(reference.value());
        assertThat(await(redis.<String, String>opsForHash().get(
                properties.getKeyPrefix() + ":receipts", field).toFuture())).isNull();
        assertThat(await(redis.opsForZSet().score(
                properties.getKeyPrefix() + ":receipts:index", field).toFuture())).isNull();
    }

    @Test
    void receiptSurvivesActiveAdvanceWithOriginalReference() {
        ActivationCommitReceiptPolicy receiptPolicy = new ActivationCommitReceiptPolicy(
                Duration.ofHours(2), Duration.ofHours(1), 20);
        ActivationCommitReference firstReference = new ActivationCommitReference("advance-reference-0001");
        StoredRoutePolicyDocument first = document("1.0.0", "advance-first");
        await(snapshotStore.commitPublication(firstReference, first, 10, receiptPolicy));
        await(snapshotStore.commitPublication(new ActivationCommitReference("advance-reference-0002"),
                document("1.1.0", "advance-second"), 10, receiptPolicy));

        var restored = await(snapshotStore.loadCommitReceipt(firstReference)).orElseThrow();
        assertThat(restored.reference()).isEqualTo(firstReference);
        assertThat(restored.finalDocument()).isEqualTo(first);
        assertThat(restored.revision()).isEqualTo(1L);
        assertThat(await(redis.<String, String>opsForHash().hasKey(
                properties.getKeyPrefix() + ":receipts", firstReference.value()).toFuture())).isFalse();
        assertThat(await(redis.<String, String>opsForHash().hasKey(
                properties.getKeyPrefix() + ":receipts", digest(firstReference.value())).toFuture())).isTrue();
    }

    @Test
    void damagedReceiptReferenceOrExpiryIndexFailsClosed() {
        ActivationCommitReceiptPolicy receiptPolicy = new ActivationCommitReceiptPolicy(
                Duration.ofHours(2), Duration.ofHours(1), 20);
        ActivationCommitReference damagedReference = new ActivationCommitReference("damage-reference-0001");
        StoredRoutePolicyDocument document = document("1.0.0", "damage");
        await(snapshotStore.commitPublication(damagedReference, document, 10, receiptPolicy));
        String receiptsKey = properties.getKeyPrefix() + ":receipts";
        String indexKey = properties.getKeyPrefix() + ":receipts:index";
        String damagedField = digest(damagedReference.value());
        String receiptJson = await(redis.<String, String>opsForHash().get(receiptsKey, damagedField).toFuture());
        await(redis.<String, String>opsForHash().put(receiptsKey, damagedField,
                receiptJson.replace(damagedReference.value(), "different-reference-0001")).toFuture());
        assertThatThrownBy(() -> await(snapshotStore.loadCommitReceipt(damagedReference)))
                .hasRootCauseInstanceOf(RedisDataIntegrityException.class);

        ActivationCommitReference missingIndexReference =
                new ActivationCommitReference("damage-reference-0002");
        await(snapshotStore.commitPublication(missingIndexReference, document, 10, receiptPolicy));
        String missingIndexField = digest(missingIndexReference.value());
        await(redis.opsForZSet().remove(indexKey, missingIndexField).toFuture());
        assertThatThrownBy(() -> await(snapshotStore.loadCommitReceipt(missingIndexReference)))
                .hasRootCauseInstanceOf(RedisDataIntegrityException.class);

        ActivationCommitReference damagedReceiptReference =
                new ActivationCommitReference("damage-reference-0003");
        await(snapshotStore.commitPublication(damagedReceiptReference, document, 10, receiptPolicy));
        String damagedReceiptField = digest(damagedReceiptReference.value());
        await(redis.<String, String>opsForHash().put(receiptsKey, damagedReceiptField, "{}").toFuture());
        assertThatThrownBy(() -> await(snapshotStore.loadCommitReceipt(damagedReceiptReference)))
                .hasRootCauseInstanceOf(RedisDataIntegrityException.class);
    }

    @Test
    void completionFailsClosedWhenReceiptPolicyCannotCoverCompletedTtl() {
        ActivationCommitReference reference = new ActivationCommitReference("coverage-reject-reference-0001");
        StoredRoutePolicyDocument document = document("1.0.0", "coverage-reject");
        SnapshotCommitResult commit = await(snapshotStore.commitPublication(reference, document, 10,
                new ActivationCommitReceiptPolicy(Duration.ofSeconds(2), Duration.ofSeconds(1), 20)));
        ActivationIdempotencyPolicy policy = new ActivationIdempotencyPolicy(
                Duration.ofSeconds(1), Duration.ofSeconds(3), 20);
        ActivationIdempotencyKey key = new ActivationIdempotencyKey("coverage-reject-key-0001");
        ActivationOperationFingerprint fingerprint = new ActivationOperationFingerprint("d".repeat(64));
        var token = await(idempotencyStore.claim(key, fingerprint, policy)).claimToken().orElseThrow();
        StoredActivationResult result = new StoredActivationResult(
                "ACTIVATED", document.version(), document.checksum(),
                Optional.of(commit.activeSnapshot().orElseThrow().revision()), Optional.of(reference),
                "POLICY_ACTIVATED", commit.activeSnapshot().orElseThrow().committedAt());

        assertThatThrownBy(() -> await(idempotencyStore.complete(key, fingerprint, token, result, policy)))
                .hasRootCauseMessage("activation claim ownership rejected");
        assertThat(await(idempotencyStore.claim(key, fingerprint, policy)).status())
                .isEqualTo(com.damai.gateway.application.port.out.ActivationClaimStatus.IN_PROGRESS);
    }

    @Test
    void receiptCapacityRejectsBeforeSnapshotMutationAndIdempotencyFencingRejectsOldOwner() {
        ActivationCommitReceiptPolicy oneReceipt = new ActivationCommitReceiptPolicy(
                Duration.ofHours(2), Duration.ofHours(1), 1);
        StoredRoutePolicyDocument first = document("1.0.0", "capacity-first");
        StoredRoutePolicyDocument second = document("1.1.0", "capacity-second");
        await(snapshotStore.commitPublication(new ActivationCommitReference("capacity-reference-001"),
                first, 10, oneReceipt));
        assertThatThrownBy(() -> await(snapshotStore.commitPublication(
                new ActivationCommitReference("capacity-reference-002"), second, 10, oneReceipt)))
                .hasRootCauseInstanceOf(RedisCapacityException.class);
        assertThat(await(snapshotStore.loadLastKnownGood())).get().extracting(RevisionedActiveSnapshot::revision)
                .isEqualTo(1L);

        ActivationIdempotencyPolicy policy = new ActivationIdempotencyPolicy(
                Duration.ofMillis(50), Duration.ofHours(1), 10);
        var firstClaim = await(idempotencyStore.claim(
                new com.damai.gateway.application.port.out.ActivationIdempotencyKey("fencing-key-001"),
                new com.damai.gateway.application.port.out.ActivationOperationFingerprint("a".repeat(64)), policy));
        var token = firstClaim.claimToken().orElseThrow();
        await(CompletableFuture.runAsync(() -> { }, CompletableFuture.delayedExecutor(100, java.util.concurrent.TimeUnit.MILLISECONDS)));
        var secondClaim = await(idempotencyStore.claim(
                new com.damai.gateway.application.port.out.ActivationIdempotencyKey("fencing-key-001"),
                new com.damai.gateway.application.port.out.ActivationOperationFingerprint("a".repeat(64)), policy));
        assertThat(secondClaim.status()).isEqualTo(com.damai.gateway.application.port.out.ActivationClaimStatus.CLAIMED);
        var currentToken = secondClaim.claimToken().orElseThrow();
        assertThat(token).isNotEqualTo(currentToken);
        StoredActivationResult result = new StoredActivationResult(
                "ACTIVATED", first.version(), first.checksum(), Optional.of(1L),
                Optional.of(new ActivationCommitReference("capacity-reference-001")),
                "POLICY_ACTIVATED", Instant.parse("2026-08-31T00:00:00Z"));
        assertThatThrownBy(() -> await(idempotencyStore.complete(
                new com.damai.gateway.application.port.out.ActivationIdempotencyKey("fencing-key-001"),
                new com.damai.gateway.application.port.out.ActivationOperationFingerprint("a".repeat(64)),
                token, result, policy))).hasRootCauseMessage("activation claim ownership rejected");
        assertThatThrownBy(() -> await(idempotencyStore.release(
                new com.damai.gateway.application.port.out.ActivationIdempotencyKey("fencing-key-001"),
                new com.damai.gateway.application.port.out.ActivationOperationFingerprint("a".repeat(64)), token)))
                .hasRootCauseMessage("activation claim ownership rejected");
        await(idempotencyStore.complete(new com.damai.gateway.application.port.out.ActivationIdempotencyKey("fencing-key-001"),
                new com.damai.gateway.application.port.out.ActivationOperationFingerprint("a".repeat(64)),
                currentToken, result, policy));
    }

    private StoredRoutePolicyDocument document(String version, String marker) {
        try {
            String canonical = new org.erdtman.jcs.JsonCanonicalizer(
                    "{\"marker\":\"" + marker + "\",\"version\":\"" + version + "\"}").getEncodedString();
            String checksum = JsonIntegrityVerifier.sha256(canonical.getBytes(StandardCharsets.UTF_8));
            String raw = "{\"version\":\"" + version + "\",\"marker\":\"" + marker
                    + "\",\"checksum\":\"" + checksum + "\"}";
            return new StoredRoutePolicyDocument(version, checksum, raw);
        } catch (java.io.IOException exception) {
            throw new IllegalStateException(exception);
        }
    }

    private static <T> T await(CompletionStage<T> stage) {
        return stage.toCompletableFuture().join();
    }

    private static String digest(String value) {
        return JsonIntegrityVerifier.sha256(value.getBytes(StandardCharsets.UTF_8));
    }

    private static void waitFor(Duration duration) {
        CompletableFuture.runAsync(() -> { }, CompletableFuture.delayedExecutor(
                duration.toMillis(), TimeUnit.MILLISECONDS)).join();
    }
}
