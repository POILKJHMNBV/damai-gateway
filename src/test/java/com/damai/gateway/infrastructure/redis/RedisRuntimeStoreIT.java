package com.damai.gateway.infrastructure.redis;

import com.damai.gateway.application.port.out.ActivationCommitReceiptPolicy;
import com.damai.gateway.application.port.out.ActivationCommitReference;
import com.damai.gateway.application.port.out.ActivationIdempotencyPolicy;
import com.damai.gateway.application.port.out.RevisionedActiveSnapshot;
import com.damai.gateway.application.port.out.SnapshotCommitOutcome;
import com.damai.gateway.application.port.out.SnapshotCommitResult;
import com.damai.gateway.application.port.out.StoredActivationResult;
import com.damai.gateway.application.port.out.StoredRoutePolicyDocument;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.CompletableFuture;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Redis 真组件证据：仅在 real-infra/Failsafe 阶段运行，普通 clean verify 不依赖 Docker 或外部 Redis。
 */
@Testcontainers
class RedisRuntimeStoreIT {

    /** 固定 Redis 主版本，覆盖 Lua、hash 和 sorted-set 原子语义。 */
    @Container
    static final GenericContainer<?> REDIS = new GenericContainer<>("redis:7.2-alpine").withExposedPorts(6379);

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
                REDIS.getHost(), REDIS.getMappedPort(6379));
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
    void receiptCapacityRejectsBeforeSnapshotMutationAndIdempotencyFencingRejectsOldOwner() {
        ActivationCommitReceiptPolicy oneReceipt = new ActivationCommitReceiptPolicy(
                Duration.ofHours(2), Duration.ofHours(1), 1);
        StoredRoutePolicyDocument first = document("1.0.0", "capacity-first");
        StoredRoutePolicyDocument second = document("1.1.0", "capacity-second");
        await(snapshotStore.commitPublication(new ActivationCommitReference("capacity-reference-001"),
                first, 10, oneReceipt));
        assertThatThrownBy(() -> await(snapshotStore.commitPublication(
                new ActivationCommitReference("capacity-reference-002"), second, 10, oneReceipt)))
                .isInstanceOf(RedisCapacityException.class);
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
                "ACTIVATED", first.version(), first.checksum(), Optional.of(1L), "POLICY_ACTIVATED",
                Instant.parse("2026-08-31T00:00:00Z"));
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
}
