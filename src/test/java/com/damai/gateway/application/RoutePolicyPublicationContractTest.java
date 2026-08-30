package com.damai.gateway.application;

import com.damai.gateway.application.port.in.routing.ActivationOutcome;
import com.damai.gateway.application.port.in.routing.PublicationExecutionStatus;
import com.damai.gateway.application.port.in.routing.RoutePolicyActivationResult;
import com.damai.gateway.application.port.in.routing.RoutePolicyPublicationResult;
import com.damai.gateway.application.port.in.routing.RoutePolicyPublicationUseCase;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Arrays;
import java.util.Optional;
import java.util.concurrent.CompletionStage;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 发布入站契约的最小测试，固定执行态与终态结果的边界。 */
class RoutePolicyPublicationContractTest {

    private static final Instant COMPLETED_AT = Instant.parse("2026-08-30T02:00:00Z");
    private static final String CHECKSUM = "a".repeat(64);

    @Test
    void inProgressHasNoTerminalResultAndCompletedRequiresOne() {
        RoutePolicyPublicationResult inProgress = RoutePolicyPublicationResult.inProgress();
        RoutePolicyActivationResult terminal = activated();
        RoutePolicyPublicationResult completed = RoutePolicyPublicationResult.completed(terminal);

        assertEquals(PublicationExecutionStatus.IN_PROGRESS, inProgress.status());
        assertTrue(inProgress.terminalResult().isEmpty());
        assertEquals(terminal, completed.terminalResult().orElseThrow());
        assertThrows(IllegalArgumentException.class, () -> new RoutePolicyPublicationResult(
                PublicationExecutionStatus.IN_PROGRESS, Optional.of(terminal)));
        assertThrows(IllegalArgumentException.class, () -> new RoutePolicyPublicationResult(
                PublicationExecutionStatus.COMPLETED, Optional.empty()));
    }

    @Test
    void successfulTerminalOutcomeRequiresPositiveRevision() {
        for (ActivationOutcome outcome : new ActivationOutcome[] {
                ActivationOutcome.ACTIVATED,
                ActivationOutcome.ROLLED_BACK,
                ActivationOutcome.UNCHANGED}) {
            assertThrows(IllegalArgumentException.class, () -> new RoutePolicyActivationResult(
                    outcome, "1.0.0", CHECKSUM, null, outcome.name(), COMPLETED_AT));
        }
        assertThrows(IllegalArgumentException.class, () -> new RoutePolicyActivationResult(
                ActivationOutcome.ACTIVATED, "1.0.0", CHECKSUM, 0L, "ACTIVATED", COMPLETED_AT));
    }

    @Test
    void unsuccessfulTerminalOutcomesMayOmitRevision() {
        for (ActivationOutcome outcome : new ActivationOutcome[] {
                ActivationOutcome.REJECTED,
                ActivationOutcome.CONFLICT,
                ActivationOutcome.SOURCE_UNAVAILABLE}) {
            RoutePolicyActivationResult result = new RoutePolicyActivationResult(
                    outcome, (String) null, null, null, outcome.name(), COMPLETED_AT);
            assertTrue(result.revision().isEmpty());
        }
    }

    @Test
    void publicReturnContractDoesNotExposeRawOrTrustedInternalTypes() throws Exception {
        for (var method : RoutePolicyPublicationUseCase.class.getDeclaredMethods()) {
            assertEquals(CompletionStage.class, method.getReturnType());
            assertTrue(method.getGenericReturnType().getTypeName().contains("RoutePolicyPublicationResult"));
            assertFalse(method.getGenericReturnType().getTypeName().contains("RoutePolicyBundle"));
            assertFalse(method.getGenericReturnType().getTypeName().contains("ValidatedRoutePolicyDocument"));
            assertFalse(method.getGenericReturnType().getTypeName().contains("ActivateRoutePolicyCommand"));
        }
        assertFalse(Arrays.stream(RoutePolicyPublicationResult.class.getRecordComponents())
                .map(component -> component.getGenericType().getTypeName())
                .anyMatch(type -> type.contains("RoutePolicyCandidate")
                        || type.contains("RoutePolicyBundle")
                        || type.contains("ValidatedRoutePolicyDocument")
                        || type.contains("ActivateRoutePolicyCommand")));
    }

    @Test
    void adminContractMatchesJavaExecutionAndTerminalRevisionRules() throws Exception {
        String contract = Files.readString(Path.of(
                "specs/001-production-grade-gateway/contracts/admin-api.yaml"));

        assertTrue(contract.contains("status: { type: string, enum: [ACCEPTED, IN_PROGRESS, COMPLETED] }"));
        assertTrue(contract.contains(
                "required: [version, checksum, revision, operationReference, committedAt]"));
        assertTrue(contract.contains("modeled by the Java port as ActivationCommitReference"));
        assertTrue(contract.contains("minLength: 16"));
        assertTrue(contract.contains("- required: [revision]"));
        assertTrue(contract.contains("outcome: { enum: [REJECTED, CONFLICT, SOURCE_UNAVAILABLE] }"));
    }

    private static RoutePolicyActivationResult activated() {
        return new RoutePolicyActivationResult(
                ActivationOutcome.ACTIVATED,
                "1.0.0",
                CHECKSUM,
                7L,
                "ACTIVATED",
                COMPLETED_AT);
    }
}
