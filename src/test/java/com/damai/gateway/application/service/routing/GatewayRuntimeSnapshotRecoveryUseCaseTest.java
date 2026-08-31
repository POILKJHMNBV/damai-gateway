package com.damai.gateway.application.service.routing;

import com.damai.gateway.application.port.in.routing.GatewayRuntimeSnapshotRecoveryResult;
import com.damai.gateway.application.port.in.routing.GatewayRuntimeSnapshotRecoveryStatus;
import com.damai.gateway.application.port.out.ActivationClaimResult;
import com.damai.gateway.application.port.out.ActivationClaimToken;
import com.damai.gateway.application.port.out.ActivationCommitReceiptPolicy;
import com.damai.gateway.application.port.out.ActivationCommitReference;
import com.damai.gateway.application.port.out.ActivationIdempotencyKey;
import com.damai.gateway.application.port.out.ActivationIdempotencyPolicy;
import com.damai.gateway.application.port.out.ActivationOperationFingerprint;
import com.damai.gateway.application.port.out.PolicyActivationIdempotencyStore;
import com.damai.gateway.application.port.out.RevisionedActiveSnapshot;
import com.damai.gateway.application.port.out.RuntimeSnapshotStore;
import com.damai.gateway.application.port.out.SnapshotCommitReceipt;
import com.damai.gateway.application.port.out.SnapshotCommitResult;
import com.damai.gateway.application.port.out.StoredActivationResult;
import com.damai.gateway.application.port.out.StoredRoutePolicyDocument;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;

import static org.assertj.core.api.Assertions.assertThat;

/** T025 启动恢复用例测试；全部状态由有状态 fake store 驱动，不连接 Redis。 */
class GatewayRuntimeSnapshotRecoveryUseCaseTest {

    private static final Instant COMMITTED_AT = Instant.parse("2026-08-31T04:00:00Z");

    @Test
    void emptyAndStoreFailuresPreserveCurrentSnapshotWithoutWrites() {
        RecoveryRuntimeStore runtime = new RecoveryRuntimeStore();
        RecordingIdempotencyStore idempotency = new RecordingIdempotencyStore();
        RoutePolicyPublicationService service = new RoutePolicyPublicationService(runtime, idempotency);

        assertStatus(service.recoverLastKnownGood(), GatewayRuntimeSnapshotRecoveryStatus.EMPTY);
        runtime.failure = new IllegalStateException("store unavailable");
        assertStatus(service.recoverLastKnownGood(), GatewayRuntimeSnapshotRecoveryStatus.STORE_UNAVAILABLE);
        assertThat(service.currentSnapshot()).isEmpty();
        assertReadOnly(runtime, idempotency, 2);
    }

    @Test
    void validNewerSnapshotInstallsIntoTheSameApplicationSnapshotHolderAndStaleDoesNotReplaceIt() {
        RecoveryRuntimeStore runtime = new RecoveryRuntimeStore();
        RecordingIdempotencyStore idempotency = new RecordingIdempotencyStore();
        RoutePolicyPublicationService service = new RoutePolicyPublicationService(runtime, idempotency);
        runtime.snapshot = snapshot(7, validDocument("1.7.0"));

        GatewayRuntimeSnapshotRecoveryResult recovered = await(service.recoverLastKnownGood());
        assertThat(recovered.status()).isEqualTo(GatewayRuntimeSnapshotRecoveryStatus.RECOVERED);
        assertThat(recovered.recoveredRevision()).contains(7L);
        var installed = service.currentSnapshot().orElseThrow();
        assertThat(installed.version()).isEqualTo("1.7.0");

        runtime.snapshot = snapshot(7, validDocument("1.8.0"));
        assertStatus(service.recoverLastKnownGood(), GatewayRuntimeSnapshotRecoveryStatus.STALE);
        assertThat(service.currentSnapshot()).containsSame(installed);
        assertReadOnly(runtime, idempotency, 2);
    }

    @Test
    void invalidChecksumSchemaAndSemanticSnapshotsAreRejectedWithoutChangingCurrentSnapshot() {
        RecoveryRuntimeStore runtime = new RecoveryRuntimeStore();
        RecordingIdempotencyStore idempotency = new RecordingIdempotencyStore();
        RoutePolicyPublicationService service = new RoutePolicyPublicationService(runtime, idempotency);
        runtime.snapshot = snapshot(3, validDocument("1.3.0"));
        assertStatus(service.recoverLastKnownGood(), GatewayRuntimeSnapshotRecoveryStatus.RECOVERED);
        var installed = service.currentSnapshot().orElseThrow();

        StoredRoutePolicyDocument valid = validDocument("1.4.0");
        runtime.snapshot = snapshot(4, new StoredRoutePolicyDocument(
                valid.version(), "a".repeat(64), valid.rawJson()));
        assertStatus(service.recoverLastKnownGood(), GatewayRuntimeSnapshotRecoveryStatus.INVALID);

        ObjectNode schemaInvalid = RoutePolicyTestDocuments.validWithChecksum();
        schemaInvalid.remove("routes");
        schemaInvalid.put("checksum", JcsCanonicalizer.sha256WithoutChecksum(schemaInvalid));
        runtime.snapshot = snapshot(5, stored(schemaInvalid));
        assertStatus(service.recoverLastKnownGood(), GatewayRuntimeSnapshotRecoveryStatus.INVALID);

        ObjectNode semanticInvalid = RoutePolicyTestDocuments.validWithChecksum();
        semanticInvalid.with("defaults").put("discoveryLocatorEnabled", true);
        semanticInvalid.put("checksum", JcsCanonicalizer.sha256WithoutChecksum(semanticInvalid));
        runtime.snapshot = snapshot(6, stored(semanticInvalid));
        assertStatus(service.recoverLastKnownGood(), GatewayRuntimeSnapshotRecoveryStatus.INVALID);

        assertThat(service.currentSnapshot()).containsSame(installed);
        assertReadOnly(runtime, idempotency, 4);
    }

    private static StoredRoutePolicyDocument validDocument(String version) {
        ObjectNode document = RoutePolicyTestDocuments.validWithChecksum();
        document.put("version", version);
        document.put("checksum", JcsCanonicalizer.sha256WithoutChecksum(document));
        return stored(document);
    }

    private static StoredRoutePolicyDocument stored(ObjectNode document) {
        return new StoredRoutePolicyDocument(
                document.path("version").asText(), document.path("checksum").asText(),
                RoutePolicyTestDocuments.raw(document));
    }

    private static RevisionedActiveSnapshot snapshot(long revision, StoredRoutePolicyDocument document) {
        return new RevisionedActiveSnapshot(revision, document, COMMITTED_AT.plusSeconds(revision));
    }

    private static void assertStatus(
            CompletionStage<GatewayRuntimeSnapshotRecoveryResult> stage,
            GatewayRuntimeSnapshotRecoveryStatus status) {
        assertThat(await(stage).status()).isEqualTo(status);
    }

    private static void assertReadOnly(
            RecoveryRuntimeStore runtime, RecordingIdempotencyStore idempotency, int expectedLoads) {
        assertThat(runtime.loadCalls).isEqualTo(expectedLoads);
        assertThat(runtime.commitCalls).isZero();
        assertThat(runtime.otherReadCalls).isZero();
        assertThat(idempotency.writeCalls).isZero();
    }

    private static <T> T await(CompletionStage<T> stage) {
        return stage.toCompletableFuture().join();
    }

    /** 记录恢复读取与所有禁止调用的快照端口方法。 */
    private static final class RecoveryRuntimeStore implements RuntimeSnapshotStore {
        private RevisionedActiveSnapshot snapshot;
        private RuntimeException failure;
        private int loadCalls;
        private int commitCalls;
        private int otherReadCalls;

        @Override
        public CompletionStage<Optional<RevisionedActiveSnapshot>> loadLastKnownGood() {
            loadCalls++;
            if (failure != null) {
                return CompletableFuture.failedFuture(failure);
            }
            return CompletableFuture.completedFuture(Optional.ofNullable(snapshot));
        }

        @Override
        public CompletionStage<Optional<StoredRoutePolicyDocument>> loadHistoricalSnapshot(
                String version, String checksum) {
            otherReadCalls++;
            return CompletableFuture.completedFuture(Optional.empty());
        }

        @Override
        public CompletionStage<SnapshotCommitResult> commitPublication(
                ActivationCommitReference reference, StoredRoutePolicyDocument document,
                int maxHistoryEntries, ActivationCommitReceiptPolicy receiptPolicy) {
            commitCalls++;
            return CompletableFuture.failedFuture(new AssertionError("recovery must not commit publication"));
        }

        @Override
        public CompletionStage<SnapshotCommitResult> commitRollback(
                ActivationCommitReference reference, StoredRoutePolicyDocument document,
                ActivationCommitReceiptPolicy receiptPolicy) {
            commitCalls++;
            return CompletableFuture.failedFuture(new AssertionError("recovery must not commit rollback"));
        }

        @Override
        public CompletionStage<Optional<SnapshotCommitReceipt>> loadCommitReceipt(
                ActivationCommitReference reference) {
            otherReadCalls++;
            return CompletableFuture.completedFuture(Optional.empty());
        }

        @Override
        public CompletionStage<Optional<String>> loadHighestAcceptedVersion() {
            otherReadCalls++;
            return CompletableFuture.completedFuture(Optional.empty());
        }
    }

    /** 记录恢复期间禁止发生的 claim、complete 与 release。 */
    private static final class RecordingIdempotencyStore implements PolicyActivationIdempotencyStore {
        private int writeCalls;

        @Override
        public CompletionStage<ActivationClaimResult> claim(
                ActivationIdempotencyKey key, ActivationOperationFingerprint fingerprint,
                ActivationIdempotencyPolicy policy) {
            writeCalls++;
            return CompletableFuture.failedFuture(new AssertionError("recovery must not claim"));
        }

        @Override
        public CompletionStage<Void> complete(
                ActivationIdempotencyKey key, ActivationOperationFingerprint fingerprint,
                ActivationClaimToken token, StoredActivationResult result,
                ActivationIdempotencyPolicy policy) {
            writeCalls++;
            return CompletableFuture.failedFuture(new AssertionError("recovery must not complete"));
        }

        @Override
        public CompletionStage<Void> release(
                ActivationIdempotencyKey key, ActivationOperationFingerprint fingerprint,
                ActivationClaimToken token) {
            writeCalls++;
            return CompletableFuture.failedFuture(new AssertionError("recovery must not release"));
        }
    }
}
