package com.damai.gateway.application;

import com.damai.gateway.application.port.out.SecretMaterial;
import com.damai.gateway.application.port.in.access.AccessEvaluationQuery;
import com.damai.gateway.application.port.in.access.AccessEvaluationUseCase;
import com.damai.gateway.application.port.in.audit.AuditRecordingResult;
import com.damai.gateway.application.port.in.audit.AuditRecordingStatus;
import com.damai.gateway.application.port.in.audit.AuditRecordingUseCase;
import com.damai.gateway.application.port.in.audit.RecordAuditEventCommand;
import com.damai.gateway.application.port.in.release.CanarySelectionQuery;
import com.damai.gateway.application.port.in.release.CanarySelectionResult;
import com.damai.gateway.application.port.in.release.CanarySelectionUseCase;
import com.damai.gateway.application.port.in.routing.ActivationOutcome;
import com.damai.gateway.application.port.in.routing.IdempotencyKey;
import com.damai.gateway.application.port.in.routing.PolicyViolation;
import com.damai.gateway.application.port.in.routing.RoutePolicyPublicationResult;
import com.damai.gateway.application.port.in.routing.PublishRoutePolicyCommand;
import com.damai.gateway.application.port.in.routing.RollbackRoutePolicyCommand;
import com.damai.gateway.application.port.in.routing.RoutePolicyCandidate;
import com.damai.gateway.application.port.in.routing.RoutePolicySourceEvent;
import com.damai.gateway.application.port.in.routing.RoutePolicySourceEventStatus;
import com.damai.gateway.application.port.in.routing.RoutePolicyActivationResult;
import com.damai.gateway.application.port.in.routing.RoutePolicyPublicationUseCase;
import com.damai.gateway.application.port.in.routing.RoutePolicyValidationUseCase;
import com.damai.gateway.application.port.in.routing.ValidateRoutePolicyCommand;
import com.damai.gateway.application.port.in.routing.ValidationResult;
import com.damai.gateway.application.port.in.traffic.TrafficEvaluationQuery;
import com.damai.gateway.application.port.in.traffic.TrafficEvaluationUseCase;
import com.damai.gateway.domain.access.AccessDecision;
import com.damai.gateway.domain.access.AccessRequest;
import com.damai.gateway.domain.access.AuthenticatedPrincipal;
import com.damai.gateway.domain.access.AuthenticationMode;
import com.damai.gateway.domain.access.SecurityPolicy;
import com.damai.gateway.domain.audit.AuditDecisionCode;
import com.damai.gateway.domain.audit.AuditEventType;
import com.damai.gateway.domain.audit.ControlPlaneAuditSourceReference;
import com.damai.gateway.domain.audit.ControlPlaneAuditEvent;
import com.damai.gateway.domain.audit.ControlPlaneAuditOperation;
import com.damai.gateway.domain.audit.ControlPlaneAuditOutcome;
import com.damai.gateway.domain.audit.GatewayAuditEvent;
import com.damai.gateway.domain.release.CanaryHashKey;
import com.damai.gateway.domain.release.CanaryPolicy;
import com.damai.gateway.domain.release.MissingIdentityAction;
import com.damai.gateway.domain.release.ReleaseTarget;
import com.damai.gateway.domain.traffic.BackendFailureMode;
import com.damai.gateway.domain.traffic.LocalConcurrencyPolicy;
import com.damai.gateway.domain.traffic.MissingKeyAction;
import com.damai.gateway.domain.traffic.TokenBucket;
import com.damai.gateway.domain.traffic.TrafficDecision;
import com.damai.gateway.domain.traffic.TrafficDecisionType;
import com.damai.gateway.domain.traffic.TrafficDimension;
import com.damai.gateway.domain.traffic.TrafficIdentity;
import com.damai.gateway.domain.traffic.TrafficPolicy;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ApplicationContractsTest {

    private static final Instant NOW = Instant.parse("2026-08-27T00:00:00Z");
    private static final String CHECKSUM = "a".repeat(64);

    @Test
    void secretMaterialCopiesBytesAndRedactsText() {
        byte[] source = {1, 2, 3};
        SecretMaterial material = new SecretMaterial(source);
        source[0] = 9;
        byte[] copy = material.copy();
        copy[1] = 8;

        assertArrayEquals(new byte[] {1, 2, 3}, material.copy());
        assertFalse(material.toString().contains("1, 2, 3"));
        assertFalse(material.isDestroyed());
        material.close();
        material.destroy();
        assertTrue(material.isDestroyed());
        assertThrows(IllegalStateException.class, material::copy);
        assertThrows(IllegalArgumentException.class, () -> new SecretMaterial(new byte[0]));
    }

    @Test
    void rawPolicyCandidateIsBoundedAndRedactedBeforeSchemaValidation() {
        RoutePolicyCandidate candidate = new RoutePolicyCandidate("{\"secret\":\"never-log\"}");
        assertEquals("{\"secret\":\"never-log\"}", candidate.json());
        assertFalse(candidate.toString().contains("never-log"));
        assertThrows(IllegalArgumentException.class,
                () -> new RoutePolicyCandidate("x".repeat(RoutePolicyCandidate.MAX_UTF8_BYTES + 1)));
        assertThrows(IllegalArgumentException.class, () -> new RoutePolicyCandidate(" "));
    }

    @Test
    void sourceEventCarriesCandidateOnlyWhenRawSourceIsAvailable() {
        RoutePolicyCandidate candidate = new RoutePolicyCandidate("{\"version\":\"1.0.0\"}");
        RoutePolicySourceEvent available = RoutePolicySourceEvent.available("nacos:gateway:policy", 1L, candidate);

        assertEquals(RoutePolicySourceEventStatus.AVAILABLE, available.status());
        assertEquals(candidate, available.candidate().orElseThrow());
        assertThrows(IllegalArgumentException.class, () -> RoutePolicySourceEvent.withoutCandidate(
                "nacos", 0L, RoutePolicySourceEventStatus.UNAVAILABLE));
        assertThrows(IllegalArgumentException.class, () -> new RoutePolicySourceEvent(
                "nacos", 1L, RoutePolicySourceEventStatus.AVAILABLE, Optional.empty()));
        assertThrows(IllegalArgumentException.class, () -> new RoutePolicySourceEvent(
                "nacos", 1L, RoutePolicySourceEventStatus.REJECTED, Optional.of(candidate)));
    }

    @Test
    void validationAndPublicationContractsExposeOnlySafeBoundaryValues() {
        PolicyViolation violation = new PolicyViolation("MISSING_REF", "routes[0]", "reference is missing");
        ValidationResult invalid = new ValidationResult(false, Optional.of("1.0.0"), Optional.of(CHECKSUM), List.of(violation));
        assertEquals(1, invalid.violations().size());
        assertFalse(java.util.Arrays.stream(ValidationResult.class.getRecordComponents())
                .anyMatch(component -> component.getType().getName().contains("RoutePolicyBundle")
                        || component.getType().getName().contains("RoutePolicyCandidate")
                        || component.getType().getName().contains("ValidatedRoutePolicyDocument")));
        assertThrows(UnsupportedOperationException.class, () -> invalid.violations().add(violation));
        assertThrows(IllegalArgumentException.class, () -> new ValidationResult(true, Optional.of(" "), Optional.of(CHECKSUM), List.of()));
        assertThrows(NullPointerException.class, () -> new ValidationResult(true, null, Optional.of(CHECKSUM), List.of()));
        assertThrows(IllegalArgumentException.class, () -> new ValidationResult(true, Optional.of("1.0.0"), Optional.of(" "), List.of()));
        assertThrows(IllegalArgumentException.class, () -> new ValidationResult(true, Optional.of("1.0.0"), Optional.of(CHECKSUM), List.of(violation)));
        assertThrows(IllegalArgumentException.class, () -> new IdempotencyKey("short"));

        assertEquals(1, RoutePolicyValidationUseCase.class.getDeclaredMethods().length);
        assertEquals("validate", RoutePolicyValidationUseCase.class.getDeclaredMethods()[0].getName());

        PublishRoutePolicyCommand publish = new PublishRoutePolicyCommand(
                new RoutePolicyCandidate("{}"), new IdempotencyKey("publish-1"));
        assertEquals(RoutePolicyCandidate.class, PublishRoutePolicyCommand.class.getRecordComponents()[0].getType());
        assertEquals("{}", publish.candidate().json());
        RollbackRoutePolicyCommand rollback = new RollbackRoutePolicyCommand(
                "1.0.0", CHECKSUM, new IdempotencyKey("rollback-1"));
        assertEquals("1.0.0", rollback.targetVersion());
        assertEquals(CHECKSUM, rollback.targetChecksum());
        assertTrue(java.util.Arrays.stream(RollbackRoutePolicyCommand.class.getRecordComponents())
                .noneMatch(component -> component.getType().getName().contains("RoutePolicyCandidate")
                        || component.getType().getName().contains("RoutePolicyBundle")));
        assertThrows(IllegalArgumentException.class, () -> new RollbackRoutePolicyCommand(
                "1.0.0", "A".repeat(64), new IdempotencyKey("rollback-1")));
    }

    @Test
    void commandsQueriesAndResultsRejectMissingRequiredValues() {
        assertThrows(IllegalArgumentException.class, () -> new ValidateRoutePolicyCommand((RoutePolicyCandidate) null));
        assertThrows(NullPointerException.class,
                () -> new PublishRoutePolicyCommand(null, new IdempotencyKey("valid-key")));
        assertThrows(IllegalArgumentException.class, () -> new ValidationResult(
                true, Optional.empty(), Optional.empty(), List.of()));

        TrafficIdentity identity = new TrafficIdentity("route", "channel", "subject", "device", "192.0.2.1");
        CanaryPolicy policy = new CanaryPolicy("canary", true, 5000, Set.of(), Set.of(), Set.of(),
                List.of(CanaryHashKey.SUBJECT), "salt-v1", target("stable"), target("canary"),
                MissingIdentityAction.STABLE);
        CanarySelectionQuery query = new CanarySelectionQuery(identity, policy);
        CanarySelectionResult result = new CanarySelectionResult(target("canary"), true, "CANARY_PERCENTAGE");

        assertEquals(identity, query.identity());
        assertTrue(result.canary());
        assertThrows(IllegalArgumentException.class, () -> new AccessEvaluationQuery(null, publicSecurityPolicy()));
        assertThrows(IllegalArgumentException.class, () -> new AccessEvaluationQuery(accessRequest(), null));
        assertThrows(IllegalArgumentException.class, () -> new TrafficEvaluationQuery(null, trafficPolicy()));
        assertThrows(IllegalArgumentException.class, () -> new TrafficEvaluationQuery(identity, null));
        assertThrows(IllegalArgumentException.class, () -> new CanarySelectionQuery(identity, null));
        assertThrows(IllegalArgumentException.class, () -> new CanarySelectionQuery(null, policy));
        assertThrows(IllegalArgumentException.class, () -> new CanarySelectionResult(null, false, "STABLE"));
        assertThrows(IllegalArgumentException.class, () -> new CanarySelectionResult(target("stable"), false, " "));
        assertThrows(NullPointerException.class, () -> new CanarySelectionResult(target("stable"), false, null));
        assertThrows(IllegalArgumentException.class, () -> new PolicyViolation(" ", "path", "message"));
        assertThrows(NullPointerException.class, () -> new PolicyViolation("CODE", null, "message"));
        assertThrows(IllegalArgumentException.class, () -> new RoutePolicyActivationResult(
                ActivationOutcome.ACTIVATED, " ", CHECKSUM, 1L, "ACTIVATED", NOW));
        assertThrows(NullPointerException.class, () -> new RoutePolicyActivationResult(
                ActivationOutcome.ACTIVATED, "1.0.0", CHECKSUM, 1L, null, NOW));
        assertThrows(IllegalArgumentException.class, () -> new AuditRecordingResult(null));
    }

    @Test
    void idempotencyKeyEnforcesTrimmedLengthBoundariesAndRedactsValue() {
        IdempotencyKey minimum = new IdempotencyKey(" 12345678 ");
        IdempotencyKey maximum = new IdempotencyKey("x".repeat(128));

        assertEquals("12345678", minimum.value());
        assertEquals(128, maximum.value().length());
        assertFalse(minimum.toString().contains("12345678"));
        assertThrows(IllegalArgumentException.class, () -> new IdempotencyKey("1234567"));
        assertThrows(IllegalArgumentException.class, () -> new IdempotencyKey("x".repeat(129)));
        assertThrows(IllegalArgumentException.class, () -> new IdempotencyKey("        "));
    }

    @Test
    void validationResultMatchesViolationsAndKeepsCollectionImmutable() {
        List<PolicyViolation> violations = new ArrayList<>(List.of(
                new PolicyViolation("MISSING_REF", "routes[0]", "reference is missing")));
        ValidationResult invalid = new ValidationResult(false, Optional.of("1.0.0"), Optional.of(CHECKSUM), violations);
        violations.clear();

        assertEquals(1, invalid.violations().size());
        assertThrows(UnsupportedOperationException.class, () -> invalid.violations().clear());
        assertThrows(IllegalArgumentException.class,
                () -> new ValidationResult(true, Optional.empty(), Optional.empty(), List.of()));
        assertThrows(IllegalArgumentException.class, () -> new ValidationResult(false, Optional.of("1.0.0"), Optional.of(CHECKSUM), List.of()));
        assertThrows(IllegalArgumentException.class, () -> new ValidationResult(true, Optional.of("1.0.0"), Optional.of(CHECKSUM), List.of(
                new PolicyViolation("MISSING_REF", "routes[0]", "reference is missing"))));
        assertThrows(NullPointerException.class, () -> new ValidationResult(false, Optional.of("1.0.0"), Optional.of(CHECKSUM), null));
        assertThrows(IllegalArgumentException.class, () -> new ValidationResult(false, Optional.of("1.0.0"), Optional.of(CHECKSUM),
                java.util.Collections.singletonList(null)));

        ValidationResult ordered = new ValidationResult(false, Optional.empty(), Optional.empty(), List.of(
                new PolicyViolation("Z", "routes[1]", "later"),
                new PolicyViolation("B", "routes[0]", "second"),
                new PolicyViolation("A", "routes[0]", "first")));
        assertEquals(List.of("first", "second", "later"),
                ordered.violations().stream().map(PolicyViolation::message).toList());
    }

    @Test
    void activationResultCoversEveryOutcomeWithoutWeakeningBoundaryValidation() {
        for (ActivationOutcome outcome : ActivationOutcome.values()) {
            assertDoesNotThrow(() -> new RoutePolicyActivationResult(
                    outcome,
                    "1.0.0",
                    CHECKSUM,
                    successful(outcome) ? 1L : null,
                    outcome.name(),
                    NOW));
        }

        RoutePolicyActivationResult result = new RoutePolicyActivationResult(
                ActivationOutcome.ACTIVATED, "1.0.0", CHECKSUM, 1L, " ACTIVATED ", NOW);
        assertEquals(Optional.of("1.0.0"), result.version());
        assertEquals(Optional.of(CHECKSUM), result.checksum());
        assertEquals(Optional.of(1L), result.revision());
        assertEquals("ACTIVATED", result.decisionCode());
        RoutePolicyActivationResult rejected = new RoutePolicyActivationResult(
                ActivationOutcome.REJECTED, (String) null, null, null, "INVALID_DOCUMENT", NOW);
        assertTrue(rejected.version().isEmpty());
        assertTrue(rejected.checksum().isEmpty());
        assertTrue(rejected.revision().isEmpty());
        assertThrows(IllegalArgumentException.class, () -> new RoutePolicyActivationResult(
                ActivationOutcome.ACTIVATED, " 1.0.0 ", CHECKSUM, 1L, "ACTIVATED", NOW));
        assertThrows(IllegalArgumentException.class, () -> new RoutePolicyActivationResult(
                ActivationOutcome.ACTIVATED, (String) null, null, 1L, "ACTIVATED", NOW));
        assertThrows(IllegalArgumentException.class, () -> new RoutePolicyActivationResult(
                null, "1.0.0", CHECKSUM, 1L, "ACTIVATED", NOW));
        assertThrows(IllegalArgumentException.class, () -> new RoutePolicyActivationResult(
                ActivationOutcome.ACTIVATED, "1.0.0", CHECKSUM, 1L, "ACTIVATED", null));
        assertThrows(IllegalArgumentException.class, () -> new RoutePolicyActivationResult(
                ActivationOutcome.REJECTED, Optional.empty(), Optional.empty(), null, "REJECTED", NOW));
    }

    @Test
    void auditCommandAcceptsRequestAndControlPlaneFactsThroughDiscriminatedBoundary() {
        GatewayAuditEvent event = new GatewayAuditEvent("event", NOW, "trace", "request", "route",
                AuditEventType.RATE_LIMITED, AuditDecisionCode.RATE_LIMITED, null, null, "channel", 429, 12,
                "v1", Map.of("policyId", "traffic-v1"));
        RecordAuditEventCommand command = new RecordAuditEventCommand(event);
        ControlPlaneAuditEvent controlPlaneEvent = new ControlPlaneAuditEvent(
                "control-event",
                NOW,
                AuditEventType.CONFIG_REJECTED,
                AuditDecisionCode.CONFIG_EMPTY,
                ControlPlaneAuditOperation.SOURCE_PUBLICATION,
                ControlPlaneAuditOutcome.SOURCE_EMPTY,
                ControlPlaneAuditSourceReference.fromSourceId("local-static-disaster-recovery"),
                1L,
                null,
                null,
                null);

        assertEquals(AuditEventType.RATE_LIMITED, command.event().eventType());
        assertEquals(controlPlaneEvent, new RecordAuditEventCommand(controlPlaneEvent).event());
        assertThrows(IllegalArgumentException.class, () -> new RecordAuditEventCommand(null));
    }

    @Test
    void inboundUseCasesExposeTypedAccessTrafficCanaryAndAuditContracts() {
        // 仅用编译期接口赋值验证契约函数签名，不构造任何生产 Service 或基础设施适配器。
        RoutePolicyValidationUseCase validation = command ->
                new ValidationResult(true, Optional.of("1.0.0"), Optional.of(CHECKSUM), List.of());
        RoutePolicyPublicationUseCase publication = new RoutePolicyPublicationUseCase() {
            @Override
            public java.util.concurrent.CompletionStage<RoutePolicyPublicationResult> publish(
                    PublishRoutePolicyCommand command) {
                return completedActivation();
            }

            @Override
            public java.util.concurrent.CompletionStage<RoutePolicyPublicationResult> rollback(
                    RollbackRoutePolicyCommand command) {
                return completedActivation();
            }
        };
        AccessEvaluationUseCase access = query -> CompletableFuture.completedFuture(
                AccessDecision.allow(200, principal(), Map.of()));
        TrafficEvaluationUseCase traffic = query -> CompletableFuture.completedFuture(
                new TrafficDecision(TrafficDecisionType.ALLOW, query.identity().routeId(), 1, null, "ALLOWED"));
        CanarySelectionUseCase canary = query -> new CanarySelectionResult(
                query.policy().stableTarget(), false, "STABLE");
        AuditRecordingUseCase audit = command -> new AuditRecordingResult(AuditRecordingStatus.ACCEPTED);

        assertTrue(validation.validate(new ValidateRoutePolicyCommand(new RoutePolicyCandidate("{}"))).valid());
        assertEquals(ActivationOutcome.ACTIVATED, publication.rollback(new RollbackRoutePolicyCommand(
                "1.0.0", CHECKSUM, new IdempotencyKey("activation-key"))).toCompletableFuture()
                .getNow(null).terminalResult().orElseThrow().outcome());
        assertEquals("ALLOW", access.evaluate(new AccessEvaluationQuery(accessRequest(), publicSecurityPolicy()))
                .toCompletableFuture().getNow(null).decisionCode());
        assertEquals("ALLOWED", traffic.evaluate(new TrafficEvaluationQuery(
                new TrafficIdentity("route", null, null, null, null), trafficPolicy()))
                .toCompletableFuture().getNow(null).decisionCode());
        assertFalse(canary.select(new CanarySelectionQuery(
                new TrafficIdentity("route", null, null, null, null), canaryPolicy())).canary());
        assertTrue(audit.record(new RecordAuditEventCommand(event())).accepted());
    }

    private static CompletableFuture<RoutePolicyPublicationResult> completedActivation() {
        return CompletableFuture.completedFuture(RoutePolicyPublicationResult.completed(
                new RoutePolicyActivationResult(
                        ActivationOutcome.ACTIVATED, "1.0.0", CHECKSUM, 1L, "ACTIVATED", NOW)));
    }

    private static boolean successful(ActivationOutcome outcome) {
        return outcome == ActivationOutcome.ACTIVATED
                || outcome == ActivationOutcome.ROLLED_BACK
                || outcome == ActivationOutcome.UNCHANGED;
    }

    private static ReleaseTarget target(String serviceId) {
        return new ReleaseTarget(serviceId, Map.of("version", serviceId));
    }

    private static AccessRequest accessRequest() {
        return new AccessRequest("GET", "/items", "", "route", null, false,
                null, null, null, null, null);
    }

    private static AuthenticatedPrincipal principal() {
        return new AuthenticatedPrincipal("subject", "user", null, null, Set.of(), Set.of(),
                AuthenticationMode.JWT, "token-id", NOW.plus(Duration.ofHours(1)));
    }

    private static SecurityPolicy publicSecurityPolicy() {
        return new SecurityPolicy(AuthenticationMode.PUBLIC, Set.of(), Set.of(), Set.of(),
                com.damai.gateway.domain.access.SignatureMode.NONE, false,
                com.damai.gateway.domain.access.EncryptionMode.NONE,
                com.damai.gateway.domain.access.EncryptionMode.NONE, false,
                com.damai.gateway.domain.access.SecurityFailureMode.DENY);
    }

    private static TrafficPolicy trafficPolicy() {
        return new TrafficPolicy("traffic", List.of(TrafficDimension.ROUTE),
                new TokenBucket(10, 10, 1), List.of(), MissingKeyAction.DENY,
                BackendFailureMode.FAIL_CLOSED, new LocalConcurrencyPolicy(1, Duration.ZERO, 0));
    }

    private static CanaryPolicy canaryPolicy() {
        return new CanaryPolicy("canary", true, 5000, Set.of(), Set.of(), Set.of(),
                List.of(CanaryHashKey.SUBJECT), "salt-v1", target("stable"), target("canary"),
                MissingIdentityAction.STABLE);
    }

    private static GatewayAuditEvent event() {
        return new GatewayAuditEvent("event", NOW, "trace", "request", "route",
                AuditEventType.RATE_LIMITED, AuditDecisionCode.RATE_LIMITED, null, null, "channel", 429, 12,
                "v1", Map.of("policyId", "traffic-v1"));
    }

    private static RoutePolicyCandidate candidate() {
        return new RoutePolicyCandidate("{\"version\":\"1.0.0\"}");
    }
}
