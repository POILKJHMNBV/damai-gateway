package com.damai.gateway.application;

import com.damai.gateway.application.port.out.ActivationCommitReceiptPolicy;
import com.damai.gateway.application.port.out.ActivationCommitReference;
import com.damai.gateway.application.port.out.RevisionedActiveSnapshot;
import com.damai.gateway.application.port.out.RuntimeSnapshotStore;
import com.damai.gateway.application.port.out.SnapshotCommitOutcome;
import com.damai.gateway.application.port.out.SnapshotCommitReceipt;
import com.damai.gateway.application.port.out.SnapshotCommitResult;
import com.damai.gateway.application.port.out.StoredRoutePolicyDocument;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** RuntimeSnapshotStore 端口的最小契约测试，不提供任何生产持久化 adapter。 */
class RuntimeSnapshotStoreContractTest {

    private static final ActivationCommitReceiptPolicy RECEIPT_POLICY =
            new ActivationCommitReceiptPolicy(Duration.ofHours(2), Duration.ofHours(1), 10);

    @Test
    void receiptRecoversOriginalCommitAfterActiveSnapshotAdvances() {
        ContractStore store = new ContractStore();
        ActivationCommitReference firstReference = new ActivationCommitReference("first-commit-reference");
        StoredRoutePolicyDocument firstDocument = document("1.0.0", "a");
        SnapshotCommitResult first = store.commitPublication(firstReference, firstDocument, 10, RECEIPT_POLICY)
                .toCompletableFuture()
                .getNow(null);

        store.commitRollback(
                        new ActivationCommitReference("second-commit-reference"),
                        document("0.9.0", "b"),
                        RECEIPT_POLICY)
                .toCompletableFuture()
                .getNow(null);

        SnapshotCommitReceipt receipt = store.loadCommitReceipt(firstReference)
                .toCompletableFuture()
                .getNow(Optional.empty())
                .orElseThrow();

        assertEquals(SnapshotCommitOutcome.COMMITTED, receipt.outcome());
        assertEquals(first.activeSnapshot().orElseThrow().revision(), receipt.revision());
        assertEquals(firstDocument, receipt.finalDocument());
        assertEquals(first.activeSnapshot().orElseThrow().committedAt(), receipt.committedAt());
        assertEquals("0.9.0", store.loadLastKnownGood().toCompletableFuture()
                .getNow(Optional.empty()).orElseThrow().activeDocument().version());
    }

    @Test
    void receiptPolicyRequiresFiniteCapacityAndTtlNotShorterThanCompletedTtl() {
        assertThrows(IllegalArgumentException.class,
                () -> new ActivationCommitReceiptPolicy(Duration.ofMinutes(59), Duration.ofHours(1), 10));
        assertThrows(IllegalArgumentException.class,
                () -> new ActivationCommitReceiptPolicy(Duration.ofHours(1), Duration.ofHours(1), 0));
        assertThrows(IllegalArgumentException.class,
                () -> new ActivationCommitReceiptPolicy(Duration.ofDays(31), Duration.ofHours(1), 10));
    }

    private static StoredRoutePolicyDocument document(String version, String checksumCharacter) {
        return new StoredRoutePolicyDocument(version, checksumCharacter.repeat(64), "{}");
    }

    /** 测试替身只演示 reference 查询不依赖当前 active，不是基础设施实现。 */
    private static final class ContractStore implements RuntimeSnapshotStore {
        private final Map<ActivationCommitReference, SnapshotCommitReceipt> receipts = new LinkedHashMap<>();
        private RevisionedActiveSnapshot active;
        private long revision;

        @Override
        public CompletionStage<Optional<RevisionedActiveSnapshot>> loadLastKnownGood() {
            return completed(Optional.ofNullable(active));
        }

        @Override
        public CompletionStage<Optional<StoredRoutePolicyDocument>> loadHistoricalSnapshot(
                String version, String checksum) {
            return completed(Optional.empty());
        }

        @Override
        public CompletionStage<SnapshotCommitResult> commitPublication(
                ActivationCommitReference reference,
                StoredRoutePolicyDocument document,
                int maxHistoryEntries,
                ActivationCommitReceiptPolicy receiptPolicy) {
            return completed(commit(reference, document));
        }

        @Override
        public CompletionStage<SnapshotCommitResult> commitRollback(
                ActivationCommitReference reference,
                StoredRoutePolicyDocument document,
                ActivationCommitReceiptPolicy receiptPolicy) {
            return completed(commit(reference, document));
        }

        @Override
        public CompletionStage<Optional<SnapshotCommitReceipt>> loadCommitReceipt(
                ActivationCommitReference reference) {
            return completed(Optional.ofNullable(receipts.get(reference)));
        }

        @Override
        public CompletionStage<Optional<String>> loadHighestAcceptedVersion() {
            return completed(Optional.empty());
        }

        private SnapshotCommitResult commit(
                ActivationCommitReference reference, StoredRoutePolicyDocument document) {
            revision++;
            Instant committedAt = Instant.parse("2026-08-30T01:00:00Z").plusSeconds(revision);
            active = new RevisionedActiveSnapshot(revision, document, committedAt);
            receipts.put(reference, new SnapshotCommitReceipt(
                    reference, SnapshotCommitOutcome.COMMITTED, revision, document, committedAt));
            return SnapshotCommitResult.committed(active);
        }

        private static <T> CompletionStage<T> completed(T value) {
            return CompletableFuture.completedFuture(value);
        }
    }
}
