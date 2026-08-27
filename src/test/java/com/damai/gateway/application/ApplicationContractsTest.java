package com.damai.gateway.application;

import com.damai.gateway.application.port.out.SecretMaterial;
import com.damai.gateway.application.port.in.access.AccessEvaluationQuery;
import com.damai.gateway.application.port.in.access.AccessEvaluationUseCase;
import com.damai.gateway.application.port.in.audit.AuditRecordingUseCase;
import com.damai.gateway.application.port.in.audit.RecordAuditEventCommand;
import com.damai.gateway.application.port.in.release.CanarySelectionQuery;
import com.damai.gateway.application.port.in.release.CanarySelectionResult;
import com.damai.gateway.application.port.in.release.CanarySelectionUseCase;
import com.damai.gateway.application.port.in.routing.ActivateRoutePolicyCommand;
import com.damai.gateway.application.port.in.routing.IdempotencyKey;
import com.damai.gateway.application.port.in.routing.PolicyViolation;
import com.damai.gateway.application.port.in.routing.RoutePolicyActivationUseCase;
import com.damai.gateway.application.port.in.routing.RoutePolicyValidationUseCase;
import com.damai.gateway.application.port.in.routing.ValidateRoutePolicyCommand;
import com.damai.gateway.application.port.in.routing.ValidationResult;
import com.damai.gateway.application.port.in.traffic.TrafficEvaluationQuery;
import com.damai.gateway.application.port.in.traffic.TrafficEvaluationUseCase;
import com.damai.gateway.domain.access.SecurityPolicy;
import com.damai.gateway.domain.audit.AuditDecisionCode;
import com.damai.gateway.domain.audit.AuditEventType;
import com.damai.gateway.domain.audit.GatewayAuditEvent;
import com.damai.gateway.domain.release.CanaryHashKey;
import com.damai.gateway.domain.release.CanaryPolicy;
import com.damai.gateway.domain.release.MissingIdentityAction;
import com.damai.gateway.domain.release.ReleaseTarget;
import com.damai.gateway.domain.routing.GatewayDefaults;
import com.damai.gateway.domain.routing.GatewayRoutePolicy;
import com.damai.gateway.domain.routing.LegacyCompatibility;
import com.damai.gateway.domain.routing.ProtocolPolicy;
import com.damai.gateway.domain.routing.ResiliencePolicy;
import com.damai.gateway.domain.routing.RoutePolicyBundle;
import com.damai.gateway.domain.routing.CircuitBreakerPolicy;
import com.damai.gateway.domain.routing.FallbackMode;
import com.damai.gateway.domain.routing.HttpMethod;
import com.damai.gateway.domain.routing.RetryPolicy;
import com.damai.gateway.domain.traffic.TrafficIdentity;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ApplicationContractsTest {

    private static final Instant NOW = Instant.parse("2026-08-27T00:00:00Z");

    @Test
    void secretMaterialCopiesBytesAndRedactsText() {
        byte[] source = {1, 2, 3};
        SecretMaterial material = new SecretMaterial(source);
        source[0] = 9;
        byte[] copy = material.copy();
        copy[1] = 8;

        assertArrayEquals(new byte[] {1, 2, 3}, material.copy());
        assertEquals(material, new SecretMaterial(new byte[] {1, 2, 3}));
        assertFalse(material.toString().contains("1, 2, 3"));
        assertThrows(IllegalArgumentException.class, () -> new SecretMaterial(new byte[0]));
    }

    @Test
    void validationResultAndActivationCommandEnforceInvariants() {
        PolicyViolation violation = new PolicyViolation("MISSING_REF", "routes[0]", "reference is missing");
        ValidationResult invalid = new ValidationResult(false, "v1", "sha256", List.of(violation));
        assertEquals(1, invalid.violations().size());
        assertThrows(UnsupportedOperationException.class, () -> invalid.violations().add(violation));
        assertThrows(IllegalArgumentException.class, () -> new ValidationResult(true, "v1", "sha256", List.of(violation)));
        assertThrows(IllegalArgumentException.class, () -> new IdempotencyKey("short"));

        ActivateRoutePolicyCommand command = new ActivateRoutePolicyCommand(bundle(), "idempotency-1");
        assertEquals("v1", command.bundle().version());
        assertFalse(command.idempotencyKey().toString().contains("idempotency-1"));
        assertThrows(IllegalArgumentException.class, () -> new ActivateRoutePolicyCommand(bundle(), (String) null));
    }

    @Test
    void serviceQueriesAreFrameworkFreeImmutableContracts() {
        TrafficIdentity identity = new TrafficIdentity("route", "channel", "subject", "device", "192.0.2.1", null);
        CanaryPolicy policy = new CanaryPolicy("canary", true, 5000, Set.of(), Set.of(), Set.of(),
                List.of(CanaryHashKey.SUBJECT), "salt-v1", target("stable"), target("canary"),
                MissingIdentityAction.STABLE);
        CanarySelectionQuery query = new CanarySelectionQuery(identity, policy);
        CanarySelectionResult result = new CanarySelectionResult(target("canary"), true, "CANARY_PERCENTAGE");

        assertEquals(identity, query.identity());
        assertTrue(result.canary());
        assertThrows(IllegalArgumentException.class, () -> new AccessEvaluationQuery(null, new SecurityPolicy()));
        assertThrows(IllegalArgumentException.class, () -> new CanarySelectionQuery(identity, null));
    }

    @Test
    void auditCommandAcceptsOnlyDomainEvent() {
        GatewayAuditEvent event = new GatewayAuditEvent("event", NOW, "trace", "request", "route",
                AuditEventType.RATE_LIMITED, AuditDecisionCode.RATE_LIMITED, null, null, "channel", 429, 12,
                "v1", Map.of("policy", "traffic-v1"));
        RecordAuditEventCommand command = new RecordAuditEventCommand(event);

        assertEquals(AuditEventType.RATE_LIMITED, command.event().eventType());
        assertThrows(IllegalArgumentException.class, () -> new RecordAuditEventCommand(null));
    }

    @Test
    void inboundUseCasesStayGroupedByCapabilityWithoutChangingSignatures() throws NoSuchMethodException {
        assertEquals(6, List.of(
                RoutePolicyValidationUseCase.class,
                RoutePolicyActivationUseCase.class,
                AccessEvaluationUseCase.class,
                TrafficEvaluationUseCase.class,
                CanarySelectionUseCase.class,
                AuditRecordingUseCase.class).size());
        assertEquals("com.damai.gateway.application.port.in.routing",
                RoutePolicyValidationUseCase.class.getPackageName());
        assertEquals("com.damai.gateway.application.port.in.access", AccessEvaluationUseCase.class.getPackageName());
        assertEquals("com.damai.gateway.application.port.in.traffic", TrafficEvaluationUseCase.class.getPackageName());
        assertEquals("com.damai.gateway.application.port.in.release", CanarySelectionUseCase.class.getPackageName());
        assertEquals("com.damai.gateway.application.port.in.audit", AuditRecordingUseCase.class.getPackageName());

        assertEquals(ValidationResult.class,
                RoutePolicyValidationUseCase.class.getMethod("validate", ValidateRoutePolicyCommand.class)
                        .getReturnType());
        assertEquals(java.util.concurrent.CompletionStage.class,
                RoutePolicyActivationUseCase.class.getMethod("activate", ActivateRoutePolicyCommand.class)
                        .getReturnType());
        assertTrue(RoutePolicyActivationUseCase.class.getMethod("activate", ActivateRoutePolicyCommand.class)
                .getGenericReturnType().getTypeName().contains("RoutePolicyActivationResult"));
        assertEquals(java.util.concurrent.CompletionStage.class,
                AccessEvaluationUseCase.class.getMethod("evaluate", AccessEvaluationQuery.class).getReturnType());
        assertTrue(AccessEvaluationUseCase.class.getMethod("evaluate", AccessEvaluationQuery.class)
                .getGenericReturnType().getTypeName().contains("AccessDecision"));
        assertEquals(java.util.concurrent.CompletionStage.class,
                TrafficEvaluationUseCase.class.getMethod("evaluate", TrafficEvaluationQuery.class).getReturnType());
        assertTrue(TrafficEvaluationUseCase.class.getMethod("evaluate", TrafficEvaluationQuery.class)
                .getGenericReturnType().getTypeName().contains("TrafficDecision"));
        assertEquals(CanarySelectionResult.class,
                CanarySelectionUseCase.class.getMethod("select", CanarySelectionQuery.class).getReturnType());
        assertEquals(java.util.concurrent.CompletionStage.class,
                AuditRecordingUseCase.class.getMethod("record", RecordAuditEventCommand.class).getReturnType());
        assertTrue(AuditRecordingUseCase.class.getMethod("record", RecordAuditEventCommand.class)
                .getGenericReturnType().getTypeName().contains("AuditRecordingResult"));
    }

    private static RoutePolicyBundle bundle() {
        GatewayRoutePolicy route = new GatewayRoutePolicy("route", URI.create("lb://items"), 0,
                List.of("/items/**"), Set.of(HttpMethod.GET), 0, "public", null, "default", null,
                new ProtocolPolicy(), new LegacyCompatibility());
        ResiliencePolicy resilience = new ResiliencePolicy(Duration.ofMillis(100), Duration.ofSeconds(1),
                new CircuitBreakerPolicy(10, 5000, Duration.ofMillis(100), Duration.ofSeconds(1)),
                new RetryPolicy(1, Set.of(HttpMethod.GET), Set.of(502), Set.of(), Duration.ZERO, Duration.ZERO,
                        Duration.ofSeconds(1)), FallbackMode.NONE, null);
        return new RoutePolicyBundle("v1", NOW, "sha256", List.of(route), Map.of("public", new SecurityPolicy()),
                Map.of(), Map.of("default", resilience), Map.of(), new GatewayDefaults());
    }

    private static ReleaseTarget target(String serviceId) {
        return new ReleaseTarget(serviceId, Map.of("version", serviceId));
    }
}
