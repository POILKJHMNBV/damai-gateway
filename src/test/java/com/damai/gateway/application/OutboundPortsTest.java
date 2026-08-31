package com.damai.gateway.application;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.lang.ArchRule;
import org.junit.jupiter.api.Test;

import com.damai.gateway.application.port.out.ActivationClaimResult;
import com.damai.gateway.application.port.out.ActivationClaimStatus;
import com.damai.gateway.application.port.out.ActivationClaimToken;
import com.damai.gateway.application.port.out.ActivationCommitReceiptPolicy;
import com.damai.gateway.application.port.out.ActivationCommitReference;
import com.damai.gateway.application.port.out.ActivationIdempotencyPolicy;
import com.damai.gateway.application.port.out.ActivationIdempotencyKey;
import com.damai.gateway.application.port.out.ActivationOperationFingerprint;
import com.damai.gateway.application.port.out.PolicyActivationIdempotencyStore;
import com.damai.gateway.application.port.out.RevisionedActiveSnapshot;
import com.damai.gateway.application.port.out.RuntimeSnapshotStore;
import com.damai.gateway.application.port.out.SnapshotCommitOutcome;
import com.damai.gateway.application.port.out.SnapshotCommitResult;
import com.damai.gateway.application.port.out.SnapshotCommitReceipt;
import com.damai.gateway.application.port.out.StoredActivationResult;
import com.damai.gateway.application.port.out.StoredRoutePolicyDocument;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.concurrent.CompletionStage;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** 应用出站端口的契约测试，确保外部运行时类型不会穿透应用边界。 */
class OutboundPortsTest {

    private static final String OUTBOUND_PORT_PACKAGE = "com.damai.gateway.application.port.out";

    @Test
    void outboundPortSignaturesExposeOnlyJdkPortAndDomainTypes() {
        JavaClasses outboundTypes = new ClassFileImporter()
                .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
                .importPackages(OUTBOUND_PORT_PACKAGE);

        ArchRule frameworkFreePortRule = classes()
                .that().resideInAPackage("..application.port.out..")
                .should().onlyDependOnClassesThat()
                .resideInAnyPackage(
                        "java..",
                        "com.damai.gateway.application.port.out..",
                        "com.damai.gateway.domain..")
                .allowEmptyShould(true);

        frameworkFreePortRule.check(outboundTypes);
    }

    @Test
    void runtimeSnapshotPortPreservesRawDocumentsAndUsesAtomicCommits() throws Exception {
        assertStagePayload(
                "loadLastKnownGood",
                "java.util.Optional<com.damai.gateway.application.port.out.RevisionedActiveSnapshot>");
        assertStage("loadHistoricalSnapshot", String.class, String.class);
        assertStagePayload(
                "commitPublication",
                SnapshotCommitResult.class.getName(),
                ActivationCommitReference.class,
                StoredRoutePolicyDocument.class,
                int.class,
                ActivationCommitReceiptPolicy.class);
        assertStagePayload(
                "commitRollback",
                SnapshotCommitResult.class.getName(),
                ActivationCommitReference.class,
                StoredRoutePolicyDocument.class,
                ActivationCommitReceiptPolicy.class);
        assertStagePayload(
                "loadCommitReceipt",
                "java.util.Optional<com.damai.gateway.application.port.out.SnapshotCommitReceipt>",
                ActivationCommitReference.class);
        assertStage("loadHighestAcceptedVersion");
    }

    @Test
    void snapshotCommitResultCarriesRevisionedActiveStateWithoutAmbiguousConflictPayload() {
        StoredRoutePolicyDocument document =
                new StoredRoutePolicyDocument("1.0.0", "a".repeat(64), "{}");
        Instant committedAt = Instant.parse("2026-08-30T01:00:00Z");
        RevisionedActiveSnapshot activeSnapshot = new RevisionedActiveSnapshot(17, document, committedAt);

        SnapshotCommitResult committed = SnapshotCommitResult.committed(activeSnapshot);
        SnapshotCommitResult idempotent = SnapshotCommitResult.idempotent(activeSnapshot);
        SnapshotCommitResult conflict = SnapshotCommitResult.conflict();

        assertEquals(SnapshotCommitOutcome.COMMITTED, committed.outcome());
        assertEquals(activeSnapshot, committed.activeSnapshot().orElseThrow());
        assertEquals(SnapshotCommitOutcome.IDEMPOTENT, idempotent.outcome());
        assertEquals(17, idempotent.activeSnapshot().orElseThrow().revision());
        assertEquals(committedAt, idempotent.activeSnapshot().orElseThrow().committedAt());
        assertEquals(SnapshotCommitOutcome.CONFLICT, conflict.outcome());
        assertEquals(Optional.empty(), conflict.activeSnapshot());
        assertThrows(IllegalArgumentException.class, () -> new RevisionedActiveSnapshot(0, document, committedAt));
        assertThrows(IllegalArgumentException.class, () -> new RevisionedActiveSnapshot(1, null, committedAt));
        assertThrows(IllegalArgumentException.class, () -> new RevisionedActiveSnapshot(1, document, null));
        assertThrows(IllegalArgumentException.class,
                () -> new SnapshotCommitResult(SnapshotCommitOutcome.COMMITTED, Optional.empty()));
        assertThrows(IllegalArgumentException.class,
                () -> new SnapshotCommitResult(SnapshotCommitOutcome.CONFLICT, Optional.of(activeSnapshot)));
    }

    @Test
    void idempotencyPortExpressesClaimCompletionAndSafeRetryRelease() throws Exception {
        assertIdempotencyStage("claim", ActivationIdempotencyKey.class, ActivationOperationFingerprint.class, ActivationIdempotencyPolicy.class);
        assertIdempotencyStage(
                "complete", ActivationIdempotencyKey.class, ActivationOperationFingerprint.class,
                ActivationClaimToken.class, StoredActivationResult.class, ActivationIdempotencyPolicy.class);
        assertIdempotencyStage(
                "release", ActivationIdempotencyKey.class, ActivationOperationFingerprint.class, ActivationClaimToken.class);
    }

    @Test
    void idempotencyPolicyAndClaimContractKeepStateBounded() {
        assertEquals("operation-key", new ActivationIdempotencyKey(" operation-key ").value());
        assertThrows(IllegalArgumentException.class, () -> new ActivationIdempotencyKey("short"));
        assertEquals("a".repeat(64), new ActivationOperationFingerprint("a".repeat(64)).value());
        assertThrows(IllegalArgumentException.class,
                () -> new ActivationOperationFingerprint("A".repeat(64)));
        assertThrows(IllegalArgumentException.class,
                () -> new ActivationIdempotencyPolicy(Duration.ZERO, Duration.ofMinutes(1), 10));
        assertThrows(IllegalArgumentException.class,
                () -> new ActivationIdempotencyPolicy(Duration.ofMinutes(1), Duration.ofDays(8), 10));
        assertThrows(IllegalArgumentException.class,
                () -> new ActivationIdempotencyPolicy(Duration.ofMinutes(1), Duration.ofMinutes(1), 0));
        assertThrows(IllegalArgumentException.class,
                () -> new ActivationIdempotencyPolicy(Duration.ofMinutes(1), Duration.ofMinutes(1), 100_001));

        StoredActivationResult stored = new StoredActivationResult(
                "ACTIVATED", "1.0.0", "b".repeat(64), Optional.of(17L),
                Optional.of(new ActivationCommitReference("commit-reference-017")), "POLICY_ACTIVATED",
                Instant.parse("2026-08-28T00:00:00Z"));
        ActivationClaimToken token = new ActivationClaimToken("claim-token-00000001");
        ActivationClaimResult claimed = new ActivationClaimResult(
                ActivationClaimStatus.CLAIMED, Optional.of(token), Optional.empty());
        ActivationClaimResult inProgress = new ActivationClaimResult(
                ActivationClaimStatus.IN_PROGRESS, Optional.empty(), Optional.empty());
        ActivationClaimResult conflict = new ActivationClaimResult(
                ActivationClaimStatus.CONFLICT, Optional.empty(), Optional.empty());
        assertEquals(token, claimed.claimToken().orElseThrow());
        assertEquals(ActivationClaimStatus.IN_PROGRESS, inProgress.status());
        assertEquals(ActivationClaimStatus.CONFLICT, conflict.status());
        assertEquals("ACTIVATED", stored.outcome());
        assertEquals(Optional.of(17L), stored.revision());
    }

    @Test
    void storedSnapshotPreservesExactRawDocumentWithinBoundedSize() {
        String checksum = "a".repeat(64);
        String rawJson = "{\n  \"version\": \"1.0.0\", \"checksum\": \"" + checksum + "\"\n}";
        StoredRoutePolicyDocument document = new StoredRoutePolicyDocument("1.0.0", checksum, rawJson);

        assertEquals(rawJson, document.rawJson());
        assertFalse(document.toString().contains(rawJson));
        assertThrows(IllegalArgumentException.class,
                () -> new StoredRoutePolicyDocument("1.0.0", checksum, " "));
        assertThrows(IllegalArgumentException.class,
                () -> new StoredRoutePolicyDocument("1.0.0", "A".repeat(64), "{}"));
        assertThrows(IllegalArgumentException.class,
                () -> new StoredRoutePolicyDocument(
                        "1.0.0", checksum, "中".repeat(StoredRoutePolicyDocument.MAX_UTF8_BYTES)));
        assertEquals(3, StoredRoutePolicyDocument.class.getRecordComponents().length);
        assertFalse(java.util.Arrays.stream(StoredRoutePolicyDocument.class.getRecordComponents())
                .anyMatch(component -> component.getType().getName()
                        .equals("com.damai.gateway.domain.routing.RoutePolicyBundle")));
    }

    @Test
    void activationClaimCarriesStoredResultOnlyForCompletedReplay() {
        StoredActivationResult stored = new StoredActivationResult(
                "ACTIVATED", "1.0.0", "b".repeat(64), Optional.of(17L),
                Optional.of(new ActivationCommitReference("commit-reference-017")), "POLICY_ACTIVATED",
                Instant.parse("2026-08-28T00:00:00Z"));

        ActivationClaimToken token = new ActivationClaimToken("claim-token-00000001");
        ActivationClaimResult claimed = new ActivationClaimResult(
                ActivationClaimStatus.CLAIMED, Optional.of(token), Optional.empty());
        ActivationClaimResult completed = new ActivationClaimResult(
                ActivationClaimStatus.COMPLETED, Optional.empty(), Optional.of(stored));

        assertEquals(ActivationClaimStatus.CLAIMED, claimed.status());
        assertEquals(stored, completed.completedResult().orElseThrow());
        assertThrows(IllegalArgumentException.class,
                () -> new ActivationClaimResult(
                        ActivationClaimStatus.COMPLETED, Optional.empty(), Optional.empty()));
        assertThrows(IllegalArgumentException.class,
                () -> new ActivationClaimResult(
                        ActivationClaimStatus.CONFLICT, Optional.empty(), Optional.of(stored)));
        assertThrows(IllegalArgumentException.class,
                () -> new ActivationClaimResult(null, Optional.empty(), Optional.empty()));
        assertThrows(IllegalArgumentException.class,
                () -> new ActivationClaimResult(
                        ActivationClaimStatus.IN_PROGRESS, Optional.of(token), Optional.empty()));
        assertThrows(IllegalArgumentException.class,
                () -> new StoredActivationResult("ACTIVATED", "1.0.0", " ", Optional.of(1L),
                        Optional.of(new ActivationCommitReference("commit-reference-001")), "CODE",
                        Instant.parse("2026-08-28T00:00:00Z")));
        assertThrows(IllegalArgumentException.class,
                () -> new StoredActivationResult(
                        "ACTIVATED", "1.0.0", "b".repeat(64), Optional.empty(),
                        Optional.of(new ActivationCommitReference("commit-reference-001")), "CODE",
                        Instant.parse("2026-08-28T00:00:00Z")));
        assertThrows(IllegalArgumentException.class,
                () -> new StoredActivationResult(
                        "REJECTED", null, null, Optional.of(1L), Optional.empty(), "CODE",
                        Instant.parse("2026-08-28T00:00:00Z")));
        assertThrows(IllegalArgumentException.class,
                () -> new StoredActivationResult(
                        "ACTIVATED", "1.0.0", "b".repeat(64), Optional.of(1L), Optional.empty(), "CODE",
                        Instant.parse("2026-08-28T00:00:00Z")));
        assertThrows(IllegalArgumentException.class,
                () -> new StoredActivationResult(
                        "REJECTED", null, null, Optional.empty(),
                        Optional.of(new ActivationCommitReference("commit-reference-001")), "CODE",
                        Instant.parse("2026-08-28T00:00:00Z")));
    }

    @Test
    void commitReferenceReceiptAndIdempotencyKeyDiagnosticsAreRedacted() {
        String secretReference = "commit-reference-secret";
        String secretKey = "idempotency-secret";
        StoredRoutePolicyDocument document =
                new StoredRoutePolicyDocument("1.0.0", "c".repeat(64), "{\"secret\":\"raw-policy\"}");
        ActivationCommitReference reference = new ActivationCommitReference(secretReference);
        SnapshotCommitReceipt receipt = new SnapshotCommitReceipt(
                reference,
                SnapshotCommitOutcome.COMMITTED,
                9,
                document,
                Instant.parse("2026-08-30T01:00:00Z"));

        assertFalse(reference.toString().contains(secretReference));
        assertFalse(receipt.toString().contains(secretReference));
        assertFalse(receipt.toString().contains("raw-policy"));
        assertFalse(new ActivationIdempotencyKey(secretKey).toString().contains(secretKey));
    }

    /** 端口契约只允许异步完成信号，避免 adapter 把阻塞存储暴露到应用层。 */
    private static void assertStage(String name, Class<?>... parameterTypes) throws Exception {
        java.lang.reflect.Method method = RuntimeSnapshotStore.class.getMethod(name, parameterTypes);
        org.junit.jupiter.api.Assertions.assertEquals(CompletionStage.class, method.getReturnType());
    }

    /** 进一步固定异步端口的载荷类型，防止 revision 或最终活动文档再次从契约中丢失。 */
    private static void assertStagePayload(
            String name, String expectedPayloadType, Class<?>... parameterTypes) throws Exception {
        java.lang.reflect.Method method = RuntimeSnapshotStore.class.getMethod(name, parameterTypes);
        org.junit.jupiter.api.Assertions.assertEquals(CompletionStage.class, method.getReturnType());
        java.lang.reflect.ParameterizedType stageType =
                (java.lang.reflect.ParameterizedType) method.getGenericReturnType();
        assertEquals(expectedPayloadType, stageType.getActualTypeArguments()[0].getTypeName());
    }

    /** 幂等端口也必须只通过异步完成信号暴露状态。 */
    private static void assertIdempotencyStage(String name, Class<?>... parameterTypes) throws Exception {
        java.lang.reflect.Method method = PolicyActivationIdempotencyStore.class.getMethod(name, parameterTypes);
        org.junit.jupiter.api.Assertions.assertEquals(CompletionStage.class, method.getReturnType());
    }
}
