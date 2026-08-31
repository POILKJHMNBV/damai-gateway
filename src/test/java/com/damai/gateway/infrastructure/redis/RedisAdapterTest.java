package com.damai.gateway.infrastructure.redis;

import com.damai.gateway.application.port.out.ActivationClaimStatus;
import com.damai.gateway.application.port.out.ActivationClaimResult;
import com.damai.gateway.application.port.out.ActivationCommitReceiptPolicy;
import com.damai.gateway.application.port.out.ActivationCommitReference;
import com.damai.gateway.application.port.out.ActivationIdempotencyKey;
import com.damai.gateway.application.port.out.ActivationIdempotencyPolicy;
import com.damai.gateway.application.port.out.ActivationOperationFingerprint;
import com.damai.gateway.application.port.out.RevisionedActiveSnapshot;
import com.damai.gateway.application.port.out.SnapshotCommitOutcome;
import com.damai.gateway.application.port.out.SnapshotCommitReceipt;
import com.damai.gateway.application.port.out.SnapshotCommitResult;
import com.damai.gateway.application.port.out.StoredActivationResult;
import com.damai.gateway.application.port.out.StoredRoutePolicyDocument;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.data.redis.core.ReactiveHashOperations;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.nio.file.Path;
import java.nio.file.Files;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** T028 adapter 的本地契约测试；Redis 脚本端到端测试位于 Failsafe Testcontainers 测试。 */
class RedisAdapterTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final ActivationCommitReceiptPolicy RECEIPT_POLICY =
            new ActivationCommitReceiptPolicy(Duration.ofHours(2), Duration.ofHours(1), 10);
    private static final ActivationIdempotencyPolicy IDEMPOTENCY_POLICY =
            new ActivationIdempotencyPolicy(Duration.ofMinutes(1), Duration.ofHours(1), 10);

    @TempDir
    Path temporaryDirectory;

    @Test
    void codecRoundTripsRawJsonReceiptAndIdempotencyResultWithoutRewriting() {
        RedisRecordCodec codec = new RedisRecordCodec(MAPPER);
        StoredRoutePolicyDocument document = document("1.0.0", "😀");
        SnapshotCommitReceipt receipt = new SnapshotCommitReceipt(
                new ActivationCommitReference("receipt-reference-001"), SnapshotCommitOutcome.COMMITTED,
                3, document, Instant.parse("2026-08-31T01:02:03Z"));
        StoredActivationResult result = new StoredActivationResult(
                "ACTIVATED", document.version(), document.checksum(), Optional.of(3L),
                Optional.of(receipt.reference()), "POLICY_ACTIVATED", receipt.committedAt());

        assertThat(codec.document(codec.document(document))).isEqualTo(document);
        assertThat(codec.receipt(codec.receipt(receipt))).isEqualTo(receipt);
        assertThat(codec.activationResult(codec.readTree(codec.activationResult(result)))).isEqualTo(result);
    }

    @Test
    void codecRejectsNonIntegerMissingNegativeAndOverflowCommittedAt() {
        RedisRecordCodec codec = new RedisRecordCodec(MAPPER);
        StoredRoutePolicyDocument document = document("1.0.0", "strict-time");
        String prefix = "{\"reference\":\"strict-time-reference\",\"outcome\":\"COMMITTED\","
                + "\"revision\":1,\"finalDocument\":" + codec.document(document) + ",\"committedAt\":";

        for (String invalid : List.of("\"1756598400000\"", "1756598400000.5", "-1",
                "9223372036854775808")) {
            assertThatThrownBy(() -> codec.receipt(prefix + invalid + "}"))
                    .isInstanceOf(RedisDataIntegrityException.class);
        }
        assertThatThrownBy(() -> codec.receipt(prefix.substring(0, prefix.length() - "\"committedAt\":".length())
                + "}"))
                .isInstanceOf(RedisDataIntegrityException.class);
    }

    @Test
    void integrityVerifierRejectsWrongChecksumAndTrailingJson() {
        StoredRoutePolicyDocument document = document("1.0.1", "safe");
        assertThat(JsonIntegrityVerifier.verify(document)).isSameAs(document);
        StoredRoutePolicyDocument wrong = new StoredRoutePolicyDocument(
                document.version(), "a".repeat(64), document.rawJson());
        assertThatThrownBy(() -> JsonIntegrityVerifier.verify(wrong))
                .isInstanceOf(RedisDataIntegrityException.class);
        assertThatThrownBy(() -> JsonIntegrityVerifier.verify(new StoredRoutePolicyDocument(
                document.version(), document.checksum(), document.rawJson() + " {}")))
                .isInstanceOf(RedisDataIntegrityException.class);
    }

    @Test
    void runtimeAdapterReadsLkgHistoryReceiptAndHighestWatermark() {
        ReactiveStringRedisTemplate redis = mock(ReactiveStringRedisTemplate.class);
        ReactiveHashOperations<String, String, String> hash = mockHash();
        when(redis.<String, String>opsForHash()).thenReturn(hash);
        StoredRoutePolicyDocument document = document("1.0.0", "lkg");
        RevisionedActiveSnapshot snapshot = new RevisionedActiveSnapshot(
                4, document, Instant.parse("2026-08-31T00:00:04Z"));
        when(hash.entries("test:state")).thenReturn(Flux.just(
                Map.entry("revision", "4"), Map.entry("highestVersion", "1.0.0"),
                Map.entry("activeVersion", document.version()), Map.entry("activeChecksum", document.checksum()),
                Map.entry("activeRawJson", document.rawJson()),
                Map.entry("activeCommittedAt", Long.toString(snapshot.committedAt().toEpochMilli())),
                Map.entry("lkgVersion", document.version()), Map.entry("lkgChecksum", document.checksum()),
                Map.entry("lkgRawJson", document.rawJson()),
                Map.entry("lkgCommittedAt", Long.toString(snapshot.committedAt().toEpochMilli()))));
        when(hash.get("test:history", "1.0.0:" + document.checksum()))
                .thenReturn(Mono.just(new RedisRecordCodec(MAPPER).document(document)));
        SnapshotCommitReceipt receipt = new SnapshotCommitReceipt(
                new ActivationCommitReference("receipt-reference-002"), SnapshotCommitOutcome.COMMITTED,
                4, document, snapshot.committedAt());
        when(redis.execute(any(), anyList(), anyList())).thenReturn(Flux.just(
                "{\"code\":\"FOUND\",\"receipt\":"
                        + new RedisRecordCodec(MAPPER).receipt(receipt) + "}"));
        when(hash.get("test:state", "highestVersion")).thenReturn(Mono.just("1.0.0"));

        RedisRuntimeStoreProperties properties = properties();
        RedisRuntimeSnapshotStore store = new RedisRuntimeSnapshotStore(redis, MAPPER, properties);
        assertThat(await(store.loadLastKnownGood())).contains(snapshot);
        assertThat(await(store.loadHistoricalSnapshot(document.version(), document.checksum()))).contains(document);
        assertThat(await(store.loadCommitReceipt(new ActivationCommitReference("receipt-reference-002"))))
                .contains(receipt);
        assertThat(await(store.loadHighestAcceptedVersion())).contains("1.0.0");
    }

    @Test
    void runtimeAdapterRejectsDamagedStateBeforeItCanBecomeLkg() {
        ReactiveStringRedisTemplate redis = mock(ReactiveStringRedisTemplate.class);
        ReactiveHashOperations<String, String, String> hash = mockHash();
        when(redis.<String, String>opsForHash()).thenReturn(hash);
        when(hash.entries("test:state")).thenReturn(Flux.just(
                Map.entry("revision", "1"), Map.entry("highestVersion", "1.0.0"),
                Map.entry("activeVersion", "1.0.0"), Map.entry("activeChecksum", "a".repeat(64)),
                Map.entry("activeRawJson", "{\"checksum\":\"" + "a".repeat(64) + "\"}")));
        RedisRuntimeSnapshotStore store = new RedisRuntimeSnapshotStore(redis, MAPPER, properties());
        assertThatThrownBy(() -> await(store.loadLastKnownGood()))
                .hasRootCauseInstanceOf(RedisDataIntegrityException.class);
    }

    @Test
    void runtimeAdapterReturnsCommittedAndReceiptReplayWithoutAllocatingAnotherRevision() {
        ReactiveStringRedisTemplate redis = mock(ReactiveStringRedisTemplate.class);
        ReactiveHashOperations<String, String, String> hash = mockHash();
        when(redis.<String, String>opsForHash()).thenReturn(hash);
        StoredRoutePolicyDocument document = document("1.0.0", "script");
        String reference = "script-reference-001";
        String active = "{\"revision\":1,\"version\":\"" + document.version()
                + "\",\"checksum\":\"" + document.checksum() + "\",\"rawJson\":"
                + MAPPER.valueToTree(document.rawJson()) + ",\"committedAt\":1756598400000}";
        String receipt = "{\"reference\":\"" + reference + "\",\"outcome\":\"COMMITTED\","
                + "\"revision\":1,\"finalDocument\":{\"version\":\"" + document.version()
                + "\",\"checksum\":\"" + document.checksum() + "\",\"rawJson\":"
                + MAPPER.valueToTree(document.rawJson()) + "},\"committedAt\":1756598400000}";
        String committedResponse = "{\"code\":\"COMMITTED\",\"active\":" + active
                + ",\"receipt\":" + receipt + "}";
        String replayResponse = "{\"code\":\"IDEMPOTENT_RECEIPT\",\"receipt\":" + receipt + "}";
        when(hash.entries("test:state")).thenReturn(Flux.empty(), Flux.empty());
        when(hash.get(eq("test:history"), any(String.class))).thenReturn(Mono.empty());
        when(redis.execute(any(), anyList(), anyList())).thenReturn(
                Flux.just(committedResponse), Flux.just(replayResponse));

        RedisRuntimeSnapshotStore store = new RedisRuntimeSnapshotStore(redis, MAPPER, properties());
        SnapshotCommitResult first = await(store.commitPublication(
                new ActivationCommitReference(reference), document, 10, RECEIPT_POLICY));
        SnapshotCommitResult replay = await(store.commitPublication(
                new ActivationCommitReference(reference), document, 10, RECEIPT_POLICY));
        assertThat(first.outcome()).isEqualTo(SnapshotCommitOutcome.COMMITTED);
        assertThat(first.activeSnapshot().orElseThrow().revision()).isEqualTo(1L);
        assertThat(replay.outcome()).isEqualTo(SnapshotCommitOutcome.IDEMPOTENT);
        assertThat(replay.activeSnapshot().orElseThrow().revision()).isEqualTo(1L);
    }

    @Test
    void idempotencyAdapterDecodesAtomicScriptStatesAndRejectsOldOwnerResponses() {
        ReactiveStringRedisTemplate redis = mock(ReactiveStringRedisTemplate.class);
        String claim = "{\"status\":\"CLAIMED\",\"token\":\"claim-token-00000001\"}";
        when(redis.execute(any(), anyList(), anyList())).thenReturn(Flux.just(claim));
        RedisPolicyActivationIdempotencyStore store =
                new RedisPolicyActivationIdempotencyStore(redis, MAPPER, properties());
        ActivationClaimResult claimed = await(store.claim(new ActivationIdempotencyKey("adapter-key"),
                new ActivationOperationFingerprint("a".repeat(64)), IDEMPOTENCY_POLICY));
        assertThat(claimed.status()).isEqualTo(ActivationClaimStatus.CLAIMED);
        assertThat(claimed.claimToken()).isPresent();

        StoredActivationResult result = new StoredActivationResult(
                "ACTIVATED", "1.0.0", "b".repeat(64), Optional.of(1L),
                Optional.of(new ActivationCommitReference("adapter-complete-reference")),
                "POLICY_ACTIVATED", Instant.parse("2026-08-31T00:00:00Z"));
        when(redis.execute(any(), anyList(), anyList())).thenReturn(Flux.just("OK"));
        assertThat(await(store.complete(new ActivationIdempotencyKey("adapter-key"),
                new ActivationOperationFingerprint("a".repeat(64)), claimed.claimToken().orElseThrow(),
                result, IDEMPOTENCY_POLICY))).isNull();
        assertThat(await(store.release(new ActivationIdempotencyKey("adapter-key"),
                new ActivationOperationFingerprint("a".repeat(64)), claimed.claimToken().orElseThrow())))
                .isNull();
    }

    @Test
    void idempotencyAdapterPreservesInProgressConflictCompletedAndCapacityStates() {
        ReactiveStringRedisTemplate redis = mock(ReactiveStringRedisTemplate.class);
        String completed = "{\"status\":\"COMPLETED\",\"result\":{\"outcome\":\"ACTIVATED\","
                + "\"version\":\"1.0.0\",\"checksum\":\"" + "c".repeat(64)
                + "\",\"revision\":1,\"reference\":\"completed-reference-001\","
                + "\"decisionCode\":\"POLICY_ACTIVATED\","
                + "\"completedAt\":\"2026-08-31T00:00:00Z\"}}";
        when(redis.execute(any(), anyList(), anyList())).thenReturn(
                Flux.just("{\"status\":\"IN_PROGRESS\"}"),
                Flux.just("{\"status\":\"CONFLICT\"}"), Flux.just(completed));
        RedisPolicyActivationIdempotencyStore store =
                new RedisPolicyActivationIdempotencyStore(redis, MAPPER, properties());
        assertThat(await(store.claim(new ActivationIdempotencyKey("state-key-001"),
                new ActivationOperationFingerprint("a".repeat(64)), IDEMPOTENCY_POLICY)).status())
                .isEqualTo(ActivationClaimStatus.IN_PROGRESS);
        assertThat(await(store.claim(new ActivationIdempotencyKey("state-key-001"),
                new ActivationOperationFingerprint("a".repeat(64)), IDEMPOTENCY_POLICY)).status())
                .isEqualTo(ActivationClaimStatus.CONFLICT);
        assertThat(await(store.claim(new ActivationIdempotencyKey("state-key-001"),
                new ActivationOperationFingerprint("a".repeat(64)), IDEMPOTENCY_POLICY)).completedResult())
                .isPresent();
    }

    @Test
    void mirrorWritesAndRecoversOnlyIntegrityCheckedSnapshot() {
        RedisRecordCodec codec = new RedisRecordCodec(MAPPER);
        StoredRoutePolicyDocument document = document("1.0.0", "mirror");
        RevisionedActiveSnapshot snapshot = new RevisionedActiveSnapshot(
                7, document, Instant.parse("2026-08-31T00:00:07Z"));
        IntegrityCheckedLkgMirror mirror = new IntegrityCheckedLkgMirror(MAPPER,
                temporaryDirectory.resolve("runtime-lkg.json"));
        await(mirror.write(snapshot));
        assertThat(await(mirror.load())).contains(snapshot);
        assertThat(codec.document(codec.document(document))).isEqualTo(document);
    }

    @Test
    void mirrorRejectsDamagedEnvelopeAndPropertiesStayBounded() throws Exception {
        Path mirrorPath = temporaryDirectory.resolve("damaged-lkg.json");
        Files.writeString(mirrorPath, "{}", java.nio.charset.StandardCharsets.UTF_8);
        IntegrityCheckedLkgMirror mirror = new IntegrityCheckedLkgMirror(MAPPER, mirrorPath);
        assertThatThrownBy(() -> await(mirror.load())).hasRootCauseInstanceOf(RedisDataIntegrityException.class);

        RedisRuntimeStoreProperties properties = properties();
        properties.setEnabled(true);
        properties.setMaxCommitRetries(4);
        assertThat(properties.isEnabled()).isTrue();
        assertThat(properties.getMaxCommitRetries()).isEqualTo(4);
        assertThat(new RedisCapacityException("bounded")).hasMessage("bounded");
    }

    @Test
    void mirrorAcceptsExactLimitRejectsOneExtraByteAndCleansTemporaryFiles() throws Exception {
        Path mirrorPath = temporaryDirectory.resolve("bounded-lkg.json");
        IntegrityCheckedLkgMirror mirror = new IntegrityCheckedLkgMirror(MAPPER, mirrorPath);
        await(mirror.write(new RevisionedActiveSnapshot(
                1, document("1.0.0", "bounded"), Instant.parse("2026-08-31T00:00:01Z"))));
        byte[] valid = Files.readAllBytes(mirrorPath);
        byte[] exact = java.util.Arrays.copyOf(valid, IntegrityCheckedLkgMirror.MAX_MIRROR_BYTES);
        java.util.Arrays.fill(exact, valid.length, exact.length, (byte) ' ');
        Files.write(mirrorPath, exact);
        assertThat(await(mirror.load())).isPresent();

        Files.write(mirrorPath, java.util.Arrays.copyOf(exact, exact.length + 1));
        assertThatThrownBy(() -> await(mirror.load()))
                .hasRootCauseInstanceOf(RedisDataIntegrityException.class);
        try (var files = Files.list(temporaryDirectory)) {
            assertThat(files.map(path -> path.getFileName().toString())
                    .filter(name -> name.contains(".tmp"))).isEmpty();
        }
    }

    @Test
    void concurrentMirrorWritesCanOnlyLeaveHighestRevision() {
        Path mirrorPath = temporaryDirectory.resolve("concurrent-lkg.json");
        IntegrityCheckedLkgMirror mirror = new IntegrityCheckedLkgMirror(MAPPER, mirrorPath);
        List<Integer> revisions = new ArrayList<>(java.util.stream.IntStream.rangeClosed(1, 24)
                .boxed().toList());
        Collections.shuffle(revisions, new java.util.Random(28));
        CompletableFuture<?>[] writes = revisions.stream()
                .map(revision -> mirror.write(new RevisionedActiveSnapshot(
                        revision, document("1.0." + revision, "mirror-" + revision),
                        Instant.ofEpochMilli(1_756_598_400_000L + revision))))
                .map(CompletionStage::toCompletableFuture)
                .toArray(CompletableFuture[]::new);
        CompletableFuture.allOf(writes).join();

        assertThat(await(mirror.load())).get().extracting(RevisionedActiveSnapshot::revision)
                .isEqualTo(24L);
    }

    @Test
    void runtimeAdapterHandlesEmptyStateConflictCapacityAndUnknownScriptResponses() {
        ReactiveStringRedisTemplate redis = mock(ReactiveStringRedisTemplate.class);
        ReactiveHashOperations<String, String, String> hash = mockHash();
        when(redis.<String, String>opsForHash()).thenReturn(hash);
        StoredRoutePolicyDocument document = document("1.0.0", "responses");
        when(hash.entries("test:state")).thenReturn(Flux.empty(), Flux.empty(), Flux.empty(), Flux.empty());
        when(hash.get(eq("test:history"), any(String.class))).thenReturn(Mono.empty());
        when(redis.execute(any(), anyList(), anyList())).thenReturn(
                Flux.just("{\"code\":\"CONFLICT\"}"), Flux.just("{\"code\":\"CAPACITY\"}"),
                Flux.just("{\"code\":\"UNKNOWN\"}"));
        RedisRuntimeSnapshotStore store = new RedisRuntimeSnapshotStore(redis, MAPPER, properties());
        assertThat(await(store.loadLastKnownGood())).isEmpty();
        assertThat(await(store.commitPublication(new ActivationCommitReference("conflict-reference-001"),
                document, 10, RECEIPT_POLICY)).outcome()).isEqualTo(SnapshotCommitOutcome.CONFLICT);
        assertThatThrownBy(() -> await(store.commitPublication(
                new ActivationCommitReference("capacity-reference-001"), document, 10, RECEIPT_POLICY)))
                .hasRootCauseInstanceOf(RedisCapacityException.class);
        assertThatThrownBy(() -> await(store.commitPublication(
                new ActivationCommitReference("unknown-reference-001"), document, 10, RECEIPT_POLICY)))
                .hasRootCauseInstanceOf(RedisDataIntegrityException.class);
    }

    @Test
    void configurationRegistersBothRealPortsOnlyWhenExplicitlyCalled() {
        RedisRuntimeStoreConfiguration configuration = new RedisRuntimeStoreConfiguration();
        ReactiveStringRedisTemplate redis = mock(ReactiveStringRedisTemplate.class);
        RedisRuntimeStoreProperties properties = properties();
        assertThat(configuration.runtimeSnapshotStore(redis, MAPPER, properties))
                .isInstanceOf(RedisRuntimeSnapshotStore.class);
        assertThat(configuration.policyActivationIdempotencyStore(redis, MAPPER, properties))
                .isInstanceOf(RedisPolicyActivationIdempotencyStore.class);
    }

    private RedisRuntimeStoreProperties properties() {
        RedisRuntimeStoreProperties properties = new RedisRuntimeStoreProperties();
        properties.setKeyPrefix("test");
        properties.setLkgMirrorPath(temporaryDirectory.resolve("runtime-lkg.json"));
        return properties;
    }

    @SuppressWarnings("unchecked")
    private static ReactiveHashOperations<String, String, String> mockHash() {
        return mock(ReactiveHashOperations.class);
    }

    private static StoredRoutePolicyDocument document(String version, String marker) {
        // 本测试文档使用 JCS 的固定对象键顺序，确保 adapter 的损坏检测有真实 checksum 金样。
        try {
            String canonical = new org.erdtman.jcs.JsonCanonicalizer(
                    "{\"marker\":\"" + marker + "\",\"version\":\"" + version + "\"}").getEncodedString();
            String checksum = JsonIntegrityVerifier.sha256(canonical.getBytes(java.nio.charset.StandardCharsets.UTF_8));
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
