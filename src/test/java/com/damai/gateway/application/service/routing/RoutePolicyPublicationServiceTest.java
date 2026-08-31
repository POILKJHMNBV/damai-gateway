package com.damai.gateway.application.service.routing;

import com.damai.gateway.application.model.GatewayRuntimeSnapshot;
import com.damai.gateway.application.port.in.routing.ActivationOutcome;
import com.damai.gateway.application.port.in.routing.IdempotencyKey;
import com.damai.gateway.application.port.in.routing.PublishRoutePolicyCommand;
import com.damai.gateway.application.port.in.routing.PublicationExecutionStatus;
import com.damai.gateway.application.port.in.routing.RollbackRoutePolicyCommand;
import com.damai.gateway.application.port.in.routing.RoutePolicyCandidate;
import com.damai.gateway.application.port.in.routing.RoutePolicyPublicationResult;
import com.damai.gateway.application.port.out.ActivationClaimResult;
import com.damai.gateway.application.port.out.ActivationClaimStatus;
import com.damai.gateway.application.port.out.ActivationClaimToken;
import com.damai.gateway.application.port.out.ActivationCommitReceiptPolicy;
import com.damai.gateway.application.port.out.ActivationCommitReference;
import com.damai.gateway.application.port.out.ActivationIdempotencyPolicy;
import com.damai.gateway.application.port.out.ActivationOperationFingerprint;
import com.damai.gateway.application.port.out.PolicyActivationIdempotencyStore;
import com.damai.gateway.application.port.out.RevisionedActiveSnapshot;
import com.damai.gateway.application.port.out.RuntimeSnapshotStore;
import com.damai.gateway.application.port.out.SnapshotCommitOutcome;
import com.damai.gateway.application.port.out.SnapshotCommitReceipt;
import com.damai.gateway.application.port.out.SnapshotCommitResult;
import com.damai.gateway.application.port.out.StoredActivationResult;
import com.damai.gateway.application.port.out.StoredRoutePolicyDocument;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ConcurrentHashMap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** T025 发布编排测试；所有出站依赖均为有状态 fake，不启动 Redis/Nacos 或 Spring wiring。 */
class RoutePolicyPublicationServiceTest {

    private static final Instant COMMITTED_AT = Instant.parse("2026-08-30T03:00:00Z");
    private static final Clock CLOCK = Clock.fixed(COMMITTED_AT, ZoneOffset.UTC);
    private static final ActivationIdempotencyPolicy IDEMPOTENCY_POLICY =
            new ActivationIdempotencyPolicy(Duration.ofMinutes(10), Duration.ofHours(24), 100);
    private static final ActivationCommitReceiptPolicy RECEIPT_POLICY =
            new ActivationCommitReceiptPolicy(Duration.ofHours(24), Duration.ofHours(24), 100);

    @Test
    void publishStartsUninitializedThenPublishesFinalStoreSnapshot() {
        FakeRuntimeStore runtime = new FakeRuntimeStore();
        FakeIdempotencyStore idempotency = new FakeIdempotencyStore();
        RoutePolicyPublicationService service = service(runtime, idempotency);

        assertThat(service.currentSnapshot()).isEmpty();
        RoutePolicyPublicationResult result = await(service.publish(publish("publish-001", "1.2.3")));

        assertThat(result.status()).isEqualTo(PublicationExecutionStatus.COMPLETED);
        assertThat(result.terminalResult().orElseThrow().outcome()).isEqualTo(ActivationOutcome.ACTIVATED);
        assertThat(result.terminalResult().orElseThrow().revision()).contains(1L);
        assertThat(result.terminalResult().orElseThrow().completedAt()).isEqualTo(COMMITTED_AT.plusSeconds(1));
        assertThat(service.currentSnapshot()).get().satisfies(snapshot -> {
            assertThat(snapshot.version()).isEqualTo("1.2.3");
            assertThat(snapshot.revision()).isEqualTo(1L);
        });
        assertThat(runtime.lastCommitReference).isNotNull();
        assertThat(idempotency.lastCompletedResult.reference()).containsSame(runtime.lastCommitReference);
    }

    @Test
    void lowerVersionIsRejectedAndEqualPrecedenceIsDelegatedToAtomicStore() {
        FakeRuntimeStore runtime = new FakeRuntimeStore();
        FakeIdempotencyStore idempotency = new FakeIdempotencyStore();
        RoutePolicyPublicationService service = service(runtime, idempotency);

        await(service.publish(publish("publish-002", "1.2.3")));
        RoutePolicyPublicationResult lower = await(service.publish(publish("publish-003", "1.2.2")));
        assertThat(lower.terminalResult().orElseThrow().outcome()).isEqualTo(ActivationOutcome.REJECTED);
        assertThat(lower.terminalResult().orElseThrow().decisionCode())
                .isEqualTo("VERSION_BELOW_HIGHEST_ACCEPTED");

        RoutePolicyPublicationResult equal = await(service.publish(publish("publish-004", "1.2.3")));
        assertThat(equal.terminalResult().orElseThrow().outcome()).isEqualTo(ActivationOutcome.UNCHANGED);
        assertThat(equal.terminalResult().orElseThrow().revision()).contains(1L);

        RoutePolicyPublicationResult equalConflict = await(service.publish(publish("publish-005", "1.2.3", "different")));
        assertThat(equalConflict.terminalResult().orElseThrow().outcome()).isEqualTo(ActivationOutcome.CONFLICT);
        assertThat(runtime.commitPublicationCalls).isEqualTo(3);
    }

    @Test
    void rollbackCanActivateOlderVersionWithHigherPersistenceRevision() {
        FakeRuntimeStore runtime = new FakeRuntimeStore();
        FakeIdempotencyStore idempotency = new FakeIdempotencyStore();
        RoutePolicyPublicationService service = service(runtime, idempotency);

        await(service.publish(publish("publish-006", "1.2.3")));
        await(service.publish(publish("publish-007", "1.3.0")));
        RoutePolicyPublicationResult rollback = await(service.rollback(
                new RollbackRoutePolicyCommand("1.2.3", runtime.document("1.2.3").checksum(),
                        new IdempotencyKey("rollback-001"))));

        assertThat(rollback.terminalResult().orElseThrow().outcome()).isEqualTo(ActivationOutcome.ROLLED_BACK);
        assertThat(rollback.terminalResult().orElseThrow().revision()).contains(3L);
        assertThat(service.currentSnapshot()).get().extracting(GatewayRuntimeSnapshot::version).isEqualTo("1.2.3");
        assertThat(runtime.highestVersion).isEqualTo("1.3.0");
    }

    @Test
    void completeReplayAndReceiptRecoveryRemainStableAfterActiveAdvances() {
        FakeRuntimeStore runtime = new FakeRuntimeStore();
        FakeIdempotencyStore idempotency = new FakeIdempotencyStore();
        RoutePolicyPublicationService service = service(runtime, idempotency);
        PublishRoutePolicyCommand command = publish("publish-008", "1.2.3");

        RoutePolicyPublicationResult first = await(service.publish(command));
        StoredActivationResult firstStored = idempotency.lastCompletedResult;
        RoutePolicyPublicationResult replay = await(service.publish(command));
        assertThat(replay).isEqualTo(first);
        assertThat(idempotency.lastCompletedResult).isSameAs(firstStored);
        assertThat(firstStored.reference()).isNotEmpty();

        idempotency.failNextComplete = true;
        PublishRoutePolicyCommand receiptCommand = publish("publish-009", "1.3.0");
        RoutePolicyPublicationResult committedDespiteCompleteFailure = await(service.publish(receiptCommand));
        assertThat(committedDespiteCompleteFailure.terminalResult().orElseThrow().revision()).contains(2L);
        assertThat(idempotency.releaseCalls).isZero();

        await(service.publish(publish("publish-010", "1.4.0")));
        RoutePolicyPublicationResult restored = await(service.publish(receiptCommand));
        assertThat(restored.terminalResult().orElseThrow().outcome()).isEqualTo(ActivationOutcome.ACTIVATED);
        assertThat(restored.terminalResult().orElseThrow().revision()).contains(2L);
        assertThat(restored.terminalResult().orElseThrow().completedAt()).isEqualTo(COMMITTED_AT.plusSeconds(2));
        assertThat(service.currentSnapshot()).get().extracting(GatewayRuntimeSnapshot::version).isEqualTo("1.4.0");
    }

    @Test
    void committedSnapshotWithFailedClientCompletionRecoversReceiptWithoutReleasingClaim() {
        FakeRuntimeStore runtime = new FakeRuntimeStore();
        FakeIdempotencyStore idempotency = new FakeIdempotencyStore();
        RoutePolicyPublicationService service = service(runtime, idempotency);
        PublishRoutePolicyCommand command = publish("publish-ambiguous-001", "1.2.3");
        runtime.failAfterCommitOnce = true;

        RoutePolicyPublicationResult recovered = await(service.publish(command));
        RoutePolicyPublicationResult replay = await(service.publish(command));

        assertThat(recovered.terminalResult().orElseThrow().outcome()).isEqualTo(ActivationOutcome.ACTIVATED);
        assertThat(recovered.terminalResult().orElseThrow().revision()).contains(1L);
        assertThat(replay).isEqualTo(recovered);
        assertThat(runtime.commitPublicationCalls).isEqualTo(1);
        assertThat(idempotency.releaseCalls).isZero();
        assertThat(idempotency.lastCompletedResult.reference()).contains(runtime.referenceForRevision(1L));
    }

    @Test
    void ambiguousCommitWithoutVisibleReceiptKeepsClaimForLaterReconciliation() {
        FakeRuntimeStore runtime = new FakeRuntimeStore();
        FakeIdempotencyStore idempotency = new FakeIdempotencyStore();
        RoutePolicyPublicationService service = service(runtime, idempotency);
        runtime.failCommitWithoutReceiptOnce = true;

        assertThatThrownBy(() -> await(service.publish(publish("publish-ambiguous-002", "1.2.3"))))
                .hasRootCauseMessage("commit outcome unknown");
        assertThat(runtime.commitPublicationCalls).isEqualTo(1);
        assertThat(idempotency.releaseCalls).isZero();
    }

    @Test
    void rollbackWithFailedClientCompletionRecoversItsCommittedReceipt() {
        FakeRuntimeStore runtime = new FakeRuntimeStore();
        FakeIdempotencyStore idempotency = new FakeIdempotencyStore();
        RoutePolicyPublicationService service = service(runtime, idempotency);
        await(service.publish(publish("publish-rollback-base", "1.2.3")));
        await(service.publish(publish("publish-rollback-new", "1.3.0")));
        runtime.failAfterRollbackCommitOnce = true;

        RoutePolicyPublicationResult recovered = await(service.rollback(new RollbackRoutePolicyCommand(
                "1.2.3", runtime.document("1.2.3").checksum(), new IdempotencyKey("rollback-ambiguous-001"))));

        assertThat(recovered.terminalResult().orElseThrow().outcome()).isEqualTo(ActivationOutcome.ROLLED_BACK);
        assertThat(recovered.terminalResult().orElseThrow().revision()).contains(3L);
        assertThat(runtime.commitRollbackCalls).isEqualTo(1);
        assertThat(idempotency.releaseCalls).isZero();
    }

    @Test
    void inProgressHasNoTerminalResultAndConcurrentSameOperationHasOneCommitOwner() {
        FakeRuntimeStore runtime = new FakeRuntimeStore();
        FakeIdempotencyStore idempotency = new FakeIdempotencyStore();
        RoutePolicyPublicationService service = service(runtime, idempotency);
        runtime.highestGate = new CompletableFuture<>();
        PublishRoutePolicyCommand command = publish("publish-011", "1.2.3");

        CompletionStage<RoutePolicyPublicationResult> owner = service.publish(command);
        RoutePolicyPublicationResult waiting = await(service.publish(command));
        assertThat(waiting.status()).isEqualTo(PublicationExecutionStatus.IN_PROGRESS);
        assertThat(waiting.terminalResult()).isEmpty();
        assertThat(runtime.commitPublicationCalls).isZero();

        runtime.highestGate.complete(Optional.empty());
        assertThat(await(owner).terminalResult().orElseThrow().outcome()).isEqualTo(ActivationOutcome.ACTIVATED);
        assertThat(runtime.commitPublicationCalls).isEqualTo(1);
    }

    @Test
    void olderPersistenceRevisionDoesNotReplaceExistingRuntimeSnapshotObject() {
        FakeRuntimeStore runtime = new FakeRuntimeStore();
        FakeIdempotencyStore idempotency = new FakeIdempotencyStore();
        RoutePolicyPublicationService service = service(runtime, idempotency);

        await(service.publish(publish("publish-012", "1.2.3")));
        GatewayRuntimeSnapshot original = service.currentSnapshot().orElseThrow();
        runtime.returnOlderRevisionOnce = true;
        RoutePolicyPublicationResult result = await(service.publish(publish("publish-013", "1.3.0")));

        assertThat(result.terminalResult().orElseThrow().revision()).contains(1L);
        assertThat(service.currentSnapshot()).containsSame(original);
        assertThat(original.version()).isEqualTo("1.2.3");
    }

    @Test
    void operationFingerprintUsesStableDomainAndSeparatesPayloadBoundaries() {
        PublishRoutePolicyCommand golden = new PublishRoutePolicyCommand(
                new RoutePolicyCandidate("{\"a\":\"b\"}"), new IdempotencyKey("golden-001"));
        assertThat(ActivationOperationFingerprintFactory.publish(golden).value())
                .isEqualTo("f19663eda362e7b00cc7733ba7afe67e49ccd53f581fdad801191f7056a9d749");

        PublishRoutePolicyCommand first = publish("publish-014", "1.2.3");
        PublishRoutePolicyCommand same = publish("publish-015", "1.2.3");
        PublishRoutePolicyCommand different = publish("publish-016", "1.2.3", "different");

        assertThat(ActivationOperationFingerprintFactory.publish(first))
                .isEqualTo(ActivationOperationFingerprintFactory.publish(same));
        assertThat(ActivationOperationFingerprintFactory.publish(first))
                .isNotEqualTo(ActivationOperationFingerprintFactory.publish(different));
        assertThat(ActivationOperationFingerprintFactory.rollback(new RollbackRoutePolicyCommand(
                "1.2.3", "a".repeat(64), new IdempotencyKey("rollback-002"))))
                .isNotEqualTo(ActivationOperationFingerprintFactory.publish(first));
    }

    private static RoutePolicyPublicationService service(
            FakeRuntimeStore runtime, FakeIdempotencyStore idempotency) {
        return new RoutePolicyPublicationService(
                new RoutePolicyValidationService(), runtime, idempotency,
                IDEMPOTENCY_POLICY, RECEIPT_POLICY, 10, CLOCK);
    }

    private static PublishRoutePolicyCommand publish(String key, String version) {
        return publish(key, version, "");
    }

    private static PublishRoutePolicyCommand publish(String key, String version, String salt) {
        var document = RoutePolicyTestDocuments.validWithChecksum();
        document.put("version", version);
        if (!salt.isEmpty()) {
            document.put("issuedAt", "2026-08-30T00:00:0" + salt.length() + "Z");
        }
        document.put("checksum", JcsCanonicalizer.sha256WithoutChecksum(document));
        return new PublishRoutePolicyCommand(new RoutePolicyCandidate(RoutePolicyTestDocuments.raw(document)),
                new IdempotencyKey(key));
    }

    private static <T> T await(CompletionStage<T> stage) {
        return stage.toCompletableFuture().join();
    }

    /** 线程安全的快照 fake；把历史、水位、revision、active 和 receipt 作为一个状态机保存。 */
    private static final class FakeRuntimeStore implements RuntimeSnapshotStore {
        private final Map<String, StoredRoutePolicyDocument> history = new HashMap<>();
        private final Map<ActivationCommitReference, SnapshotCommitReceipt> receipts = new HashMap<>();
        private long revision;
        private RevisionedActiveSnapshot active;
        private String highestVersion;
        private int commitPublicationCalls;
        private int commitRollbackCalls;
        private ActivationCommitReference lastCommitReference;
        private CompletableFuture<Optional<String>> highestGate;
        private boolean returnOlderRevisionOnce;
        private boolean failAfterCommitOnce;
        private boolean failCommitWithoutReceiptOnce;
        private boolean failAfterRollbackCommitOnce;

        @Override
        public synchronized CompletionStage<Optional<RevisionedActiveSnapshot>> loadLastKnownGood() {
            return CompletableFuture.completedFuture(Optional.ofNullable(active));
        }

        @Override
        public synchronized CompletionStage<Optional<StoredRoutePolicyDocument>> loadHistoricalSnapshot(
                String version, String checksum) {
            return CompletableFuture.completedFuture(Optional.ofNullable(history.get(version + ":" + checksum)));
        }

        @Override
        public synchronized CompletionStage<SnapshotCommitResult> commitPublication(
                ActivationCommitReference reference, StoredRoutePolicyDocument document, int maxHistoryEntries,
                ActivationCommitReceiptPolicy receiptPolicy) {
            commitPublicationCalls++;
            lastCommitReference = reference;
            if (failCommitWithoutReceiptOnce) {
                failCommitWithoutReceiptOnce = false;
                return CompletableFuture.failedFuture(new IllegalStateException("commit outcome unknown"));
            }
            if (highestVersion != null && com.damai.gateway.domain.DomainValidation.comparePolicyVersions(
                    document.version(), highestVersion) == 0) {
                if (active != null && active.activeDocument().checksum().equals(document.checksum())) {
                    return CompletableFuture.completedFuture(SnapshotCommitResult.idempotent(active));
                } else {
                    return CompletableFuture.completedFuture(SnapshotCommitResult.conflict());
                }
            }
            SnapshotCommitResult result = commit(reference, document, SnapshotCommitOutcome.COMMITTED);
            if (failAfterCommitOnce) {
                failAfterCommitOnce = false;
                return CompletableFuture.failedFuture(new IllegalStateException("commit response unavailable"));
            }
            return CompletableFuture.completedFuture(result);
        }

        @Override
        public synchronized CompletionStage<SnapshotCommitResult> commitRollback(
                ActivationCommitReference reference, StoredRoutePolicyDocument document,
                ActivationCommitReceiptPolicy receiptPolicy) {
            commitRollbackCalls++;
            lastCommitReference = reference;
            SnapshotCommitResult result = active != null && active.activeDocument().equals(document)
                    ? SnapshotCommitResult.idempotent(active)
                    : commit(reference, document, SnapshotCommitOutcome.COMMITTED);
            if (failAfterRollbackCommitOnce) {
                failAfterRollbackCommitOnce = false;
                return CompletableFuture.failedFuture(new IllegalStateException("rollback response unavailable"));
            }
            return CompletableFuture.completedFuture(result);
        }

        @Override
        public synchronized CompletionStage<Optional<SnapshotCommitReceipt>> loadCommitReceipt(
                ActivationCommitReference reference) {
            return CompletableFuture.completedFuture(Optional.ofNullable(receipts.get(reference)));
        }

        @Override
        public synchronized CompletionStage<Optional<String>> loadHighestAcceptedVersion() {
            if (highestGate != null) {
                return highestGate;
            }
            return CompletableFuture.completedFuture(Optional.ofNullable(highestVersion));
        }

        private SnapshotCommitResult commit(
                ActivationCommitReference reference, StoredRoutePolicyDocument document, SnapshotCommitOutcome outcome) {
            revision++;
            Instant committedAt = COMMITTED_AT.plusSeconds(revision);
            RevisionedActiveSnapshot persisted = new RevisionedActiveSnapshot(revision, document, committedAt);
            active = returnOlderRevisionOnce
                    ? new RevisionedActiveSnapshot(1L, document("1.2.3"), COMMITTED_AT.plusSeconds(1)) : persisted;
            returnOlderRevisionOnce = false;
            history.put(document.version() + ":" + document.checksum(), document);
            if (highestVersion == null || com.damai.gateway.domain.DomainValidation.comparePolicyVersions(
                    document.version(), highestVersion) > 0) {
                highestVersion = document.version();
            }
            SnapshotCommitReceipt receipt = new SnapshotCommitReceipt(
                    reference, outcome, persisted.revision(), persisted.activeDocument(), persisted.committedAt());
            receipts.put(reference, receipt);
            return SnapshotCommitResult.committed(active);
        }

        private StoredRoutePolicyDocument document(String version) {
            return history.values().stream().filter(document -> document.version().equals(version)).findFirst().orElseThrow();
        }

        private ActivationCommitReference referenceForRevision(long expectedRevision) {
            return receipts.entrySet().stream()
                    .filter(entry -> entry.getValue().revision() == expectedRevision)
                    .map(Map.Entry::getKey)
                    .findFirst()
                    .orElseThrow();
        }
    }

    /** 线程安全的幂等 fake；记录 fencing token、完成记录和安全 release 次数。 */
    private static final class FakeIdempotencyStore implements PolicyActivationIdempotencyStore {
        private final Map<String, Entry> entries = new ConcurrentHashMap<>();
        private long tokenSequence;
        private int releaseCalls;
        private boolean failNextComplete;
        private StoredActivationResult lastCompletedResult;

        @Override
        public synchronized CompletionStage<ActivationClaimResult> claim(
                com.damai.gateway.application.port.out.ActivationIdempotencyKey key,
                ActivationOperationFingerprint fingerprint,
                ActivationIdempotencyPolicy policy) {
            Entry entry = entries.get(key.value());
            if (entry == null) {
                ActivationClaimToken token = new ActivationClaimToken("claim-token-" + String.format("%08d", ++tokenSequence));
                entries.put(key.value(), new Entry(fingerprint, token, null));
                return completed(new ActivationClaimResult(ActivationClaimStatus.CLAIMED, Optional.of(token), Optional.empty()));
            }
            if (!entry.fingerprint().equals(fingerprint)) {
                return completed(new ActivationClaimResult(ActivationClaimStatus.CONFLICT, Optional.empty(), Optional.empty()));
            }
            return entry.result() == null
                    ? completed(new ActivationClaimResult(ActivationClaimStatus.IN_PROGRESS, Optional.empty(), Optional.empty()))
                    : completed(new ActivationClaimResult(ActivationClaimStatus.COMPLETED, Optional.empty(), Optional.of(entry.result())));
        }

        @Override
        public synchronized CompletionStage<Void> complete(
                com.damai.gateway.application.port.out.ActivationIdempotencyKey key,
                ActivationOperationFingerprint fingerprint, ActivationClaimToken token,
                StoredActivationResult result, ActivationIdempotencyPolicy policy) {
            if (failNextComplete) {
                failNextComplete = false;
                return CompletableFuture.failedFuture(new IllegalStateException("complete unavailable"));
            }
            Entry entry = entries.get(key.value());
            if (entry == null || !entry.fingerprint().equals(fingerprint) || !entry.token().equals(token)) {
                return CompletableFuture.failedFuture(new IllegalStateException("fencing token rejected"));
            }
            lastCompletedResult = result;
            entries.put(key.value(), new Entry(fingerprint, token, result));
            return completed(null);
        }

        @Override
        public synchronized CompletionStage<Void> release(
                com.damai.gateway.application.port.out.ActivationIdempotencyKey key,
                ActivationOperationFingerprint fingerprint, ActivationClaimToken token) {
            releaseCalls++;
            Entry entry = entries.get(key.value());
            if (entry == null || entry.result() != null || !entry.fingerprint().equals(fingerprint)
                    || !entry.token().equals(token)) {
                return CompletableFuture.failedFuture(new IllegalStateException("fencing token rejected"));
            }
            entries.remove(key.value());
            return completed(null);
        }

        private static <T> CompletionStage<T> completed(T value) {
            return CompletableFuture.completedFuture(value);
        }

        private record Entry(ActivationOperationFingerprint fingerprint, ActivationClaimToken token,
                             StoredActivationResult result) {}
    }
}
