package com.damai.gateway.application;

import com.damai.gateway.application.port.out.ActivationClaimResult;
import com.damai.gateway.application.port.out.ActivationClaimStatus;
import com.damai.gateway.application.port.out.ActivationIdempotencyPolicy;
import com.damai.gateway.application.port.out.ActivationIdempotencyKey;
import com.damai.gateway.application.port.out.ActivationClaimToken;
import com.damai.gateway.application.port.out.ActivationCommitReference;
import com.damai.gateway.application.port.out.ActivationOperationFingerprint;
import com.damai.gateway.application.port.out.PolicyActivationIdempotencyStore;
import com.damai.gateway.application.port.out.StoredActivationResult;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Map;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** 幂等端口契约测试，使用测试内存双验证同键重放、并发和载荷冲突语义。 */
class IdempotencyPortContractTest {

    private static final ActivationIdempotencyPolicy POLICY = new ActivationIdempotencyPolicy(
            java.time.Duration.ofMinutes(1), java.time.Duration.ofHours(1), 100);
    private static final ActivationIdempotencyKey KEY = new ActivationIdempotencyKey("same-key");
    private static final ActivationOperationFingerprint FINGERPRINT =
            new ActivationOperationFingerprint("a".repeat(64));
    private static final ActivationOperationFingerprint DIFFERENT_FINGERPRINT =
            new ActivationOperationFingerprint("b".repeat(64));

    @Test
    void sameKeySamePayloadReplaysAndDifferentPayloadConflicts() {
        InMemoryIdempotencyStore store = new InMemoryIdempotencyStore();
        ActivationClaimResult first = store.claim(KEY, FINGERPRINT, POLICY).toCompletableFuture().getNow(null);
        ActivationClaimResult inProgress = store.claim(KEY, FINGERPRINT, POLICY).toCompletableFuture().getNow(null);
        assertEquals(ActivationClaimStatus.CLAIMED, first.status());
        assertEquals(ActivationClaimStatus.IN_PROGRESS, inProgress.status());

        StoredActivationResult result = new StoredActivationResult(
                "ACTIVATED", "1.0.0", "c".repeat(64), Optional.of(1L),
                Optional.of(new ActivationCommitReference("commit-reference-001")), "POLICY_ACTIVATED",
                Instant.parse("2026-08-28T00:00:00Z"));
        store.complete(KEY, FINGERPRINT, first.claimToken().orElseThrow(), result, POLICY)
                .toCompletableFuture().getNow(null);

        ActivationClaimResult replay = store.claim(KEY, FINGERPRINT, POLICY).toCompletableFuture().getNow(null);
        ActivationClaimResult conflict = store.claim(KEY, DIFFERENT_FINGERPRINT, POLICY)
                .toCompletableFuture().getNow(null);
        assertEquals(ActivationClaimStatus.COMPLETED, replay.status());
        assertEquals(result, replay.completedResult().orElseThrow());
        assertEquals(ActivationClaimStatus.CONFLICT, conflict.status());
    }

    @Test
    void concurrentSameKeyClaimsHaveExactlyOneOwner() {
        InMemoryIdempotencyStore store = new InMemoryIdempotencyStore();
        List<CompletableFuture<ActivationClaimResult>> claims = IntStream.range(0, 32)
                .mapToObj(ignored -> store.claim(new ActivationIdempotencyKey("concurrent-key"), FINGERPRINT, POLICY)
                        .toCompletableFuture())
                .toList();
        CompletableFuture.allOf(claims.toArray(CompletableFuture[]::new)).getNow(null);

        long owners = claims.stream()
                .map(claim -> claim.getNow(null))
                .filter(result -> result.status() == ActivationClaimStatus.CLAIMED)
                .count();
        assertEquals(1, owners);
    }

    @Test
    void expiredOwnerCannotCompleteOrReleaseAReclaimedOperation() {
        InMemoryIdempotencyStore store = new InMemoryIdempotencyStore();
        ActivationClaimResult first = store.claim(KEY, FINGERPRINT, POLICY).toCompletableFuture().getNow(null);
        ActivationClaimToken staleToken = first.claimToken().orElseThrow();
        ActivationClaimToken currentToken = store.expireAndReclaim(KEY, FINGERPRINT);
        StoredActivationResult result = new StoredActivationResult(
                "ACTIVATED", "1.0.0", "c".repeat(64), Optional.of(1L),
                Optional.of(new ActivationCommitReference("commit-reference-001")), "POLICY_ACTIVATED",
                Instant.parse("2026-08-28T00:00:00Z"));

        assertThrows(IllegalStateException.class, () -> store.complete(
                KEY, FINGERPRINT, staleToken, result, POLICY));
        assertThrows(IllegalStateException.class, () -> store.release(KEY, FINGERPRINT, staleToken));
        store.complete(KEY, FINGERPRINT, currentToken, result, POLICY).toCompletableFuture().getNow(null);
        assertEquals(ActivationClaimStatus.COMPLETED,
                store.claim(KEY, FINGERPRINT, POLICY).toCompletableFuture().getNow(null).status());
    }

    /** 测试替身仅验证端口约定，不代表任何 Redis/Kafka/Nacos 基础设施实现。 */
    private static final class InMemoryIdempotencyStore implements PolicyActivationIdempotencyStore {
        private final Map<String, Entry> entries = new ConcurrentHashMap<>();
        private long fencingSequence;

        @Override
        public synchronized CompletionStage<ActivationClaimResult> claim(
                ActivationIdempotencyKey key, ActivationOperationFingerprint fingerprint, ActivationIdempotencyPolicy policy) {
            Entry existing = entries.get(key.value());
            if (existing == null) {
                ActivationClaimToken token = nextToken();
                entries.put(key.value(), new Entry(fingerprint, token, null));
                return completed(new ActivationClaimResult(
                        ActivationClaimStatus.CLAIMED, Optional.of(token), Optional.empty()));
            }
            if (!existing.fingerprint().equals(fingerprint)) {
                return completed(new ActivationClaimResult(
                        ActivationClaimStatus.CONFLICT, Optional.empty(), Optional.empty()));
            }
            if (existing.result() == null) {
                return completed(new ActivationClaimResult(
                        ActivationClaimStatus.IN_PROGRESS, Optional.empty(), Optional.empty()));
            }
            return completed(new ActivationClaimResult(
                    ActivationClaimStatus.COMPLETED, Optional.empty(), Optional.of(existing.result())));
        }

        @Override
        public synchronized CompletionStage<Void> complete(
                ActivationIdempotencyKey key, ActivationOperationFingerprint fingerprint, ActivationClaimToken claimToken,
                StoredActivationResult result, ActivationIdempotencyPolicy policy) {
            Entry existing = entries.get(key.value());
            if (existing == null || !existing.fingerprint().equals(fingerprint)
                    || !existing.claimToken().equals(claimToken) || existing.result() != null) {
                throw new IllegalStateException("claim ownership lost");
            }
            entries.put(key.value(), new Entry(fingerprint, claimToken, result));
            return completed(null);
        }

        @Override
        public synchronized CompletionStage<Void> release(
                ActivationIdempotencyKey key, ActivationOperationFingerprint fingerprint, ActivationClaimToken claimToken) {
            Entry existing = entries.get(key.value());
            if (existing == null || existing.result() != null || !existing.fingerprint().equals(fingerprint)
                    || !existing.claimToken().equals(claimToken)) {
                throw new IllegalStateException("claim ownership lost");
            }
            entries.remove(key.value());
            return completed(null);
        }

        private synchronized ActivationClaimToken expireAndReclaim(
                ActivationIdempotencyKey key, ActivationOperationFingerprint fingerprint) {
            ActivationClaimToken token = nextToken();
            entries.put(key.value(), new Entry(fingerprint, token, null));
            return token;
        }

        private ActivationClaimToken nextToken() {
            fencingSequence++;
            return new ActivationClaimToken("claim-token-" + String.format("%08d", fencingSequence));
        }

        private static <T> CompletionStage<T> completed(T value) {
            return CompletableFuture.completedFuture(value);
        }

        private record Entry(
                ActivationOperationFingerprint fingerprint,
                ActivationClaimToken claimToken,
                StoredActivationResult result) {}
    }
}
