package com.damai.gateway.domain;

import com.damai.gateway.domain.access.AccessDecision;
import com.damai.gateway.domain.access.AccessRequest;
import com.damai.gateway.domain.access.AuthenticatedPrincipal;
import com.damai.gateway.domain.access.AuthenticationMode;
import com.damai.gateway.domain.access.ChannelCredentialSet;
import com.damai.gateway.domain.access.CredentialStatus;
import com.damai.gateway.domain.access.EncryptionMode;
import com.damai.gateway.domain.access.SecurityPolicy;
import com.damai.gateway.domain.audit.AuditDecisionCode;
import com.damai.gateway.domain.audit.AuditEventType;
import com.damai.gateway.domain.audit.GatewayAuditEvent;
import com.damai.gateway.domain.release.CanaryHashKey;
import com.damai.gateway.domain.release.CanaryPolicy;
import com.damai.gateway.domain.release.MissingIdentityAction;
import com.damai.gateway.domain.release.ReleaseTarget;
import com.damai.gateway.domain.routing.CircuitBreakerPolicy;
import com.damai.gateway.domain.routing.FallbackMode;
import com.damai.gateway.domain.routing.GatewayDefaults;
import com.damai.gateway.domain.routing.GatewayRoutePolicy;
import com.damai.gateway.domain.routing.HttpMethod;
import com.damai.gateway.domain.routing.LegacyCompatibility;
import com.damai.gateway.domain.routing.ProtocolPolicy;
import com.damai.gateway.domain.routing.ResiliencePolicy;
import com.damai.gateway.domain.routing.RetryPolicy;
import com.damai.gateway.domain.routing.RoutePolicyBundle;
import com.damai.gateway.domain.traffic.BackendFailureMode;
import com.damai.gateway.domain.traffic.LocalConcurrencyPolicy;
import com.damai.gateway.domain.traffic.MissingKeyAction;
import com.damai.gateway.domain.traffic.QuotaWindow;
import com.damai.gateway.domain.traffic.TokenBucket;
import com.damai.gateway.domain.traffic.TrafficDecision;
import com.damai.gateway.domain.traffic.TrafficDecisionType;
import com.damai.gateway.domain.traffic.TrafficDimension;
import com.damai.gateway.domain.traffic.TrafficIdentity;
import com.damai.gateway.domain.traffic.TrafficPolicy;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DomainModelsTest {

    private static final Instant NOW = Instant.parse("2026-08-26T00:00:00Z");

    @Test
    void routeBundleCopiesCollectionsAndValidatesReferences() {
        Map<String, SecurityPolicy> security = new HashMap<>();
        security.put("public", new SecurityPolicy());
        Map<String, ResiliencePolicy> resilience = new HashMap<>();
        resilience.put("default", resiliencePolicy());
        List<GatewayRoutePolicy> routes = List.of(route());
        RoutePolicyBundle bundle = new RoutePolicyBundle("v1", NOW, "sha256", routes, security, Map.of(), resilience,
                Map.of(), new GatewayDefaults());

        security.put("later", new SecurityPolicy());

        assertEquals(1, bundle.routes().size());
        assertThrows(UnsupportedOperationException.class, () -> bundle.securityPolicies().put("x", new SecurityPolicy()));
        assertThrows(IllegalArgumentException.class, () -> new RoutePolicyBundle(
                "v1", NOW, "sha256", List.of(route(), route()), Map.of("public", new SecurityPolicy()), Map.of(),
                resilience, Map.of(), new GatewayDefaults()));
    }

    @Test
    void routeAndProtocolRejectUnsafeCombinations() {
        assertThrows(IllegalArgumentException.class, () -> new ProtocolPolicy(
                false, true, 1, 1, Set.of(), Set.of(), false, false));
        assertThrows(IllegalArgumentException.class, () -> new GatewayRoutePolicy(
                "r", URI.create("http://downstream"), 1, List.of("/api/**"), Set.of(), 0,
                "public", null, "default", null, new ProtocolPolicy(), new LegacyCompatibility()));
        assertThrows(IllegalArgumentException.class, () -> new GatewayRoutePolicy(
                "r", URI.create("lb://downstream"), 1, List.of("/api/**"), Set.of(), 0,
                "public", null, "default", null, new ProtocolPolicy(true, false, 1, 1, Set.of(), Set.of(), false, true),
                new LegacyCompatibility(false, false, true)));
    }

    @Test
    void accessModelsNormalizeAndRedactSensitiveValues() {
        AccessRequest request = new AccessRequest(" get ", "/v1/items", "a=1", "items", null, false, null,
                null, null, null, "127.0.0.1", Set.of(" read "), Set.of(" viewer "));
        assertEquals("GET", request.method());
        assertEquals(Set.of("read"), request.requestedScopes());
        assertEquals(Set.of("viewer"), request.requestedRoles());

        AuthenticatedPrincipal principal = new AuthenticatedPrincipal(
                "subject", "user", null, null, Set.of("viewer"), Set.of("read"), AuthenticationMode.JWT,
                "raw-token-id", NOW.plus(Duration.ofHours(1)));
        AccessDecision decision = AccessDecision.allow(200, principal,
                Map.of("token", "raw-token", "decision", "accepted"));

        assertEquals("[REDACTED]", decision.auditAttributes().get("token"));
        assertEquals("accepted", decision.auditAttributes().get("decision"));
        assertTrue(decision.toString().contains("[REDACTED]"));
        assertFalse(principal.toString().contains("raw-token-id"));
        assertThrows(IllegalArgumentException.class, () -> AccessDecision.allow(401, principal, Map.of()));
        assertThrows(IllegalArgumentException.class, () -> new AccessRequest(
                "GET", "items", "", "route", null, false, null, null, null, null, null));
    }

    @Test
    void channelCredentialSetUsesReferencesAndValidatesWindows() {
        ChannelCredentialSet credential = new ChannelCredentialSet(
                "partner", "v2", CredentialStatus.ACTIVE, NOW, NOW.plus(Duration.ofHours(1)), "HMAC-SHA256",
                "vault://verify", "vault://encrypt", "vault://legacy", Duration.ofSeconds(5), Duration.ofMinutes(2));

        assertEquals("v2", credential.version().value());
        assertFalse(credential.toString().contains("vault://verify"));
        assertFalse(credential.toString().contains("vault://legacy"));
        assertThrows(IllegalArgumentException.class, () -> new ChannelCredentialSet(
                "partner", "v2", CredentialStatus.ACTIVE, NOW.plus(Duration.ofHours(1)), NOW, "HMAC-SHA256",
                "verify", "encrypt", null, Duration.ZERO, Duration.ofMinutes(1)));
        ChannelCredentialSet revoked = new ChannelCredentialSet(
                "partner", "v2", CredentialStatus.REVOKED, NOW, null, "HMAC-SHA256",
                "verify", "encrypt", null, Duration.ZERO, Duration.ofMinutes(1));
        assertEquals(CredentialStatus.REVOKED, revoked.status());
    }

    @Test
    void trafficModelsEnforceBoundsAndKeepOrderedDimensions() {
        assertEquals(new TokenBucket(10.0, 20, 1), new TokenBucket(10.0, 20, 1));
        List<TrafficDimension> dimensions = List.of(TrafficDimension.ROUTE, TrafficDimension.PRINCIPAL);
        TrafficPolicy policy = new TrafficPolicy("rush", dimensions,
                new TokenBucket(10.0, 20, 1), List.of(new QuotaWindow(Duration.ofMinutes(1), 100)),
                MissingKeyAction.DENY, BackendFailureMode.LOCAL_FALLBACK,
                new LocalConcurrencyPolicy(4, Duration.ZERO, 8));
        assertEquals(dimensions, policy.dimensions());
        assertThrows(UnsupportedOperationException.class, () -> policy.dimensions().add(TrafficDimension.IP));
        assertThrows(IllegalArgumentException.class, () -> new TokenBucket(1.0, 1, 2));
        assertThrows(IllegalArgumentException.class, () -> new TrafficPolicy("bad",
                List.of(TrafficDimension.ROUTE, TrafficDimension.ROUTE), new TokenBucket(1, 1, 1), List.of(),
                MissingKeyAction.DENY, BackendFailureMode.FAIL_CLOSED, new LocalConcurrencyPolicy(1, Duration.ZERO, 0)));
        assertInstanceOf(TrafficDecision.class, new TrafficDecision(
                TrafficDecisionType.REJECT, "rush", 0, Duration.ofSeconds(1), "RATE_LIMITED"));
    }

    @Test
    void resilienceCanaryAndAuditModelsValidateCriticalRanges() {
        assertThrows(IllegalArgumentException.class, () -> new RetryPolicy(
                2, Set.of(HttpMethod.POST), Set.of(503), Set.of(), Duration.ofMillis(10), Duration.ZERO,
                Duration.ofSeconds(1)));
        assertThrows(IllegalArgumentException.class, () -> new CanaryPolicy(
                "canary", true, 10_001, Set.of(), Set.of(), Set.of(), List.of(CanaryHashKey.SUBJECT), "salt-v1",
                target("stable"), target("canary"), MissingIdentityAction.STABLE));

        Map<String, String> attributes = new HashMap<>();
        attributes.put("secret", "do-not-publish");
        GatewayAuditEvent event = new GatewayAuditEvent("event", NOW, "trace", "request", "route",
                AuditEventType.SIGNATURE_FAILED, AuditDecisionCode.INVALID_SIGNATURE, "subject-hash", "ip-hash",
                "channel", 403, 0, "v1", attributes);
        attributes.put("safe", "mutable-source");

        assertEquals("[REDACTED]", event.safeAttributes().get("secret"));
        assertFalse(event.safeAttributes().containsKey("safe"));
        assertThrows(UnsupportedOperationException.class, () -> event.safeAttributes().put("x", "y"));
    }

    private static GatewayRoutePolicy route() {
        return new GatewayRoutePolicy("route", URI.create("lb://items"), 10, List.of("/items/**"),
                new HashSet<>(Set.of(HttpMethod.GET)), 0, "public", null, "default", null,
                new ProtocolPolicy(), new LegacyCompatibility());
    }

    private static ResiliencePolicy resiliencePolicy() {
        return new ResiliencePolicy(Duration.ofSeconds(1), Duration.ofSeconds(2),
                new CircuitBreakerPolicy(10, 5000, Duration.ofMillis(500), Duration.ofSeconds(5)),
                new RetryPolicy(1, Set.of(HttpMethod.GET), Set.of(502), Set.of(), Duration.ZERO, Duration.ZERO,
                        Duration.ofSeconds(2)), FallbackMode.PROBLEM_DETAIL, null);
    }

    private static ReleaseTarget target(String service) {
        return new ReleaseTarget(service, Map.of("version", service));
    }
}
