package com.damai.gateway.domain;

import com.damai.gateway.domain.access.AccessDecision;
import com.damai.gateway.domain.access.AccessRequest;
import com.damai.gateway.domain.access.AuthenticatedPrincipal;
import com.damai.gateway.domain.access.AuthenticationMode;
import com.damai.gateway.domain.access.ChannelCredentialSet;
import com.damai.gateway.domain.access.CredentialStatus;
import com.damai.gateway.domain.access.EncryptionMode;
import com.damai.gateway.domain.access.SecurityPolicy;
import com.damai.gateway.domain.access.SignatureMetadata;
import com.damai.gateway.domain.audit.AuditDecisionCode;
import com.damai.gateway.domain.audit.AuditEventType;
import com.damai.gateway.domain.audit.GatewayAuditEvent;
import com.damai.gateway.domain.audit.PseudonymousIdentifier;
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
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DomainModelsTest {

    private static final Instant NOW = Instant.parse("2026-08-26T00:00:00Z");
    private static final String CHECKSUM = "a".repeat(64);
    private static final PseudonymousIdentifier PSEUDONYM =
            new PseudonymousIdentifier("v1", CHECKSUM);

    @Test
    void routeBundleCopiesCollectionsAndValidatesReferences() {
        Map<String, SecurityPolicy> security = new HashMap<>();
        security.put("public", publicSecurityPolicy());
        Map<String, com.damai.gateway.domain.traffic.TrafficPolicy> traffic = new HashMap<>();
        traffic.put("traffic", trafficPolicy());
        Map<String, ResiliencePolicy> resilience = new HashMap<>();
        resilience.put("default", resiliencePolicy());
        Map<String, CanaryPolicy> canary = new HashMap<>();
        canary.put("canary", canaryPolicy());
        List<GatewayRoutePolicy> routes = new ArrayList<>(List.of(route("route", "traffic", "canary")));
        RoutePolicyBundle bundle = new RoutePolicyBundle("1.0.0", NOW, CHECKSUM, routes, security, traffic, resilience,
                canary, new GatewayDefaults());

        routes.clear();
        security.put("later", publicSecurityPolicy());
        traffic.clear();
        resilience.clear();
        canary.clear();

        assertEquals(1, bundle.routes().size());
        assertEquals(1, bundle.securityPolicies().size());
        assertEquals(1, bundle.trafficPolicies().size());
        assertEquals(1, bundle.resiliencePolicies().size());
        assertEquals(1, bundle.canaryPolicies().size());
        assertEquals(CHECKSUM, bundle.checksum());
        assertThrows(UnsupportedOperationException.class, () -> bundle.routes().clear());
        assertThrows(UnsupportedOperationException.class, () -> bundle.securityPolicies().put("x", publicSecurityPolicy()));
        assertThrows(UnsupportedOperationException.class, () -> bundle.trafficPolicies().clear());
        assertThrows(UnsupportedOperationException.class, () -> bundle.resiliencePolicies().clear());
        assertThrows(UnsupportedOperationException.class, () -> bundle.canaryPolicies().clear());
        assertThrows(IllegalArgumentException.class, () -> new RoutePolicyBundle(
                "1.0.0", NOW, CHECKSUM, List.of(route(), route()), Map.of("public", publicSecurityPolicy()), Map.of(),
                Map.of("default", resiliencePolicy()), Map.of(), new GatewayDefaults()));
        GatewayRoutePolicy referencedRoute = route("referenced", "traffic", "canary");
        assertThrows(IllegalArgumentException.class, () -> new RoutePolicyBundle(
                "1.0.0", NOW, CHECKSUM, List.of(referencedRoute), Map.of(), Map.of("traffic", trafficPolicy()),
                Map.of("default", resiliencePolicy()), Map.of("canary", canaryPolicy()), new GatewayDefaults()));
        assertThrows(IllegalArgumentException.class, () -> new RoutePolicyBundle(
                "1.0.0", NOW, CHECKSUM, List.of(referencedRoute), Map.of("public", publicSecurityPolicy()),
                Map.of("traffic", trafficPolicy()), Map.of(), Map.of("canary", canaryPolicy()), new GatewayDefaults()));
        assertThrows(IllegalArgumentException.class, () -> new RoutePolicyBundle(
                "1.0.0", NOW, CHECKSUM, List.of(referencedRoute), Map.of("public", publicSecurityPolicy()), Map.of(),
                Map.of("default", resiliencePolicy()), Map.of("canary", canaryPolicy()), new GatewayDefaults()));
        assertThrows(IllegalArgumentException.class, () -> new RoutePolicyBundle(
                "1.0.0", NOW, CHECKSUM, List.of(referencedRoute), Map.of("public", publicSecurityPolicy()),
                Map.of("traffic", trafficPolicy()), Map.of("default", resiliencePolicy()), Map.of(), new GatewayDefaults()));
        assertThrows(IllegalArgumentException.class, () -> new RoutePolicyBundle(
                "v1", NOW, CHECKSUM, List.of(route()), Map.of("public", publicSecurityPolicy()), Map.of(),
                Map.of("default", resiliencePolicy()), Map.of(), new GatewayDefaults()));
        assertThrows(IllegalArgumentException.class, () -> new RoutePolicyBundle(
                "1.0.0", NOW, "not-a-checksum", List.of(route()), Map.of("public", publicSecurityPolicy()), Map.of(),
                Map.of("default", resiliencePolicy()), Map.of(), new GatewayDefaults()));
        assertThrows(IllegalArgumentException.class, () -> new RoutePolicyBundle(
                "1.0.0", NOW, CHECKSUM, List.of(route()), Map.of("public", publicSecurityPolicy()),
                Map.of("alias", trafficPolicy()), Map.of("default", resiliencePolicy()), Map.of(), new GatewayDefaults()));
        assertThrows(IllegalArgumentException.class, () -> new RoutePolicyBundle(
                "1.0.0", NOW, CHECKSUM, List.of(route()), Map.of("public", publicSecurityPolicy()), Map.of(),
                Map.of("default", resiliencePolicy()), Map.of("alias", canaryPolicy()), new GatewayDefaults()));
    }

    @Test
    void semVerUsesStrictSyntaxAndPrecedence() {
        for (String version : List.of(
                "0.0.0", "1.2.3", "1.0.0-0", "1.0.0-alpha", "1.0.0-alpha.1",
                "1.0.0-0A", "1.0.0+001", "1.0.0-alpha+001")) {
            assertDoesNotThrow(() -> DomainValidation.policyVersion(version));
        }
        for (String version : List.of(
                "01.0.0", "1.01.0", "1.0.01", "1.0.0-01", "1.0.0-alpha.01",
                "1.0.0-", "1.0.0-alpha..1", "1.0.0+", "1.0.0+build+other",
                " 1.0.0", "1.0.0 ", "1.0", "v1.0.0")) {
            assertThrows(IllegalArgumentException.class, () -> DomainValidation.policyVersion(version));
        }

        assertTrue(DomainValidation.comparePolicyVersions("1.0.0-alpha", "1.0.0") < 0);
        assertTrue(DomainValidation.comparePolicyVersions("1.0.0-2", "1.0.0-10") < 0);
        assertTrue(DomainValidation.comparePolicyVersions("1.0.0-alpha", "1.0.0-1") > 0);
        assertEquals(0, DomainValidation.comparePolicyVersions("1.0.0+build.1", "1.0.0+build.2"));
    }

    @Test
    void checksumRequiresExactLowercaseSha256Boundary() {
        assertEquals(CHECKSUM, DomainValidation.sha256Checksum(CHECKSUM));
        assertThrows(IllegalArgumentException.class, () -> DomainValidation.sha256Checksum("A".repeat(64)));
        assertThrows(IllegalArgumentException.class, () -> DomainValidation.sha256Checksum("a".repeat(63)));
        assertThrows(IllegalArgumentException.class, () -> DomainValidation.sha256Checksum("a".repeat(65)));
        assertThrows(IllegalArgumentException.class, () -> DomainValidation.sha256Checksum("a".repeat(63) + "g"));
        assertThrows(IllegalArgumentException.class, () -> DomainValidation.sha256Checksum(" " + CHECKSUM));
        assertThrows(IllegalArgumentException.class, () -> DomainValidation.sha256Checksum(CHECKSUM + " "));
    }

    @Test
    void routeAndProtocolRejectUnsafeCombinations() {
        assertDoesNotThrow(() -> routeWithUri(URI.create("lb://downstream")));
        assertDoesNotThrow(() -> routeWithUri(URI.create("https://downstream.example")));
        assertThrows(IllegalArgumentException.class, () -> new ProtocolPolicy(
                false, true, 1, 1, Set.of(), Set.of(), false, false));
        assertThrows(IllegalArgumentException.class, () -> new ProtocolPolicy(
                true, false, 1, 1, Set.of(), Set.of(), true, false));
        assertThrows(IllegalArgumentException.class, () -> new ProtocolPolicy(
                true, true, 1, 1, Set.of(), Set.of(), true, false));
        assertThrows(IllegalArgumentException.class, () -> routeWithUri(URI.create("http://downstream")));
        assertThrows(IllegalArgumentException.class, () -> routeWithUri(URI.create("file:///tmp/payload")));
        assertThrows(IllegalArgumentException.class, () -> routeWithUri(URI.create("https://user:secret@downstream")));
        assertThrows(IllegalArgumentException.class, () -> routeWithUri(URI.create("https://downstream/path#fragment")));
        assertThrows(IllegalArgumentException.class, () -> new GatewayRoutePolicy(
                "r", URI.create("http://downstream"), 1, List.of("/api/**"), Set.of(), 0,
                "public", null, "default", null, new ProtocolPolicy(), new LegacyCompatibility()));
        assertThrows(IllegalArgumentException.class, () -> routeWithMethod(HttpMethod.CONNECT));
        assertThrows(IllegalArgumentException.class, () -> routeWithMethod(HttpMethod.TRACE));
        GatewayRoutePolicy streamingRoute = new GatewayRoutePolicy(
                "stream", URI.create("lb://downstream"), 1, List.of("/stream/**"), Set.of(), 0,
                "encrypted", null, "default", null,
                new ProtocolPolicy(true, true, 1, 1, Set.of(), Set.of(), false, false), new LegacyCompatibility());
        assertThrows(IllegalArgumentException.class, () -> new RoutePolicyBundle(
                "1.0.0", NOW, CHECKSUM, List.of(streamingRoute),
                Map.of("encrypted", securityPolicy(EncryptionMode.HYBRID_V2)), Map.of(),
                Map.of("default", resiliencePolicy()), Map.of(), new GatewayDefaults()));
    }

    @Test
    void accessModelsNormalizeAndRedactSensitiveValues() {
        Set<String> scopes = new HashSet<>(Set.of(" read "));
        Set<String> roles = new HashSet<>(Set.of(" viewer "));
        AccessRequest request = new AccessRequest(" get ", "/v1/items", "a=1", "items", null, false, null,
                null, null, null, "127.0.0.1", scopes, roles);
        scopes.add("write");
        roles.add("operator");
        assertEquals("GET", request.method());
        assertEquals(Set.of("read"), request.requestedScopes());
        assertEquals(Set.of("viewer"), request.requestedRoles());
        assertThrows(UnsupportedOperationException.class, () -> request.requestedScopes().add("write"));
        assertThrows(UnsupportedOperationException.class, () -> request.requestedRoles().clear());

        AuthenticatedPrincipal principal = new AuthenticatedPrincipal(
                "subject", "user", null, null, Set.of("viewer"), Set.of("read"), AuthenticationMode.JWT,
                "raw-token-id", NOW.plus(Duration.ofHours(1)));
        AccessDecision decision = AccessDecision.allow(200, principal,
                Map.of("policyId", "access-v1"));

        assertEquals("access-v1", decision.auditAttributes().get("policyId"));
        assertThrows(IllegalArgumentException.class,
                () -> AccessDecision.allow(200, principal, Map.of("token", "raw-token")));
        assertThrows(IllegalArgumentException.class,
                () -> AccessDecision.allow(200, principal, Map.of("note", "secret-under-benign-key")));
        assertFalse(decision.toString().contains("subject"));
        assertFalse(decision.toString().contains("viewer"));
        assertFalse(decision.toString().contains("read"));
        assertFalse(principal.toString().contains("raw-token-id"));
        assertFalse(principal.toString().contains("subject"));
        assertFalse(principal.toString().contains("user"));
        assertFalse(principal.toString().contains("viewer"));
        assertFalse(principal.toString().contains("read"));
        SignatureMetadata metadata = new SignatureMetadata("HMAC-SHA256", "signature-secret", "v2");
        assertFalse(metadata.toString().contains("signature-secret"));
        assertDoesNotThrow(() -> AccessDecision.allow(204, principal, Map.of()));
        assertDoesNotThrow(() -> AccessDecision.deny("AUTH_REQUIRED", 401, Map.of()));
        assertThrows(IllegalArgumentException.class, () -> AccessDecision.allow(199, principal, Map.of()));
        assertThrows(IllegalArgumentException.class, () -> AccessDecision.allow(300, principal, Map.of()));
        assertThrows(IllegalArgumentException.class, () -> AccessDecision.deny("AUTH_REQUIRED", 399, Map.of()));
        assertThrows(IllegalArgumentException.class, () -> new AccessDecision(
                false, "FORBIDDEN", 403, principal, Map.of()));
        assertThrows(IllegalArgumentException.class, () -> AccessDecision.allow(401, principal, Map.of()));
        assertThrows(IllegalArgumentException.class, () -> new AccessRequest(
                "GET", "items", "", "route", null, false, null, null, null, null, null));
    }

    @Test
    void legacyCompatibilityUsesOnlyNonEncryptionCompatibilityFields() {
        LegacyCompatibility compatibility = new LegacyCompatibility(true, true, true);

        assertTrue(compatibility.legacyErrorEnvelope());
        assertTrue(compatibility.legacyIdentityHeaders());
        assertTrue(compatibility.forceHttp200Errors());
        assertThrows(NoSuchMethodException.class, () -> SecurityPolicy.class.getDeclaredConstructor());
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
        assertThrows(IllegalArgumentException.class, () -> new ChannelCredentialSet(
                "partner", "v2", CredentialStatus.ACTIVE, NOW, NOW, "HMAC-SHA256",
                "verify", "encrypt", null, Duration.ZERO, Duration.ofMinutes(1)));
        assertThrows(IllegalArgumentException.class, () -> new ChannelCredentialSet(
                "partner", "v2", CredentialStatus.ACTIVE, NOW, null, "HMAC-SHA256",
                "verify", "encrypt", null, Duration.ofSeconds(-1), Duration.ofMinutes(1)));
        assertThrows(IllegalArgumentException.class, () -> new ChannelCredentialSet(
                "partner", "v2", CredentialStatus.ACTIVE, NOW, null, "HMAC-SHA256",
                "verify", "encrypt", null, Duration.ZERO, Duration.ZERO));
        ChannelCredentialSet revoked = new ChannelCredentialSet(
                "partner", "v2", CredentialStatus.REVOKED, NOW, null, "HMAC-SHA256",
                "verify", "encrypt", null, Duration.ZERO, Duration.ofMinutes(1));
        assertEquals(CredentialStatus.REVOKED, revoked.status());
        assertFalse(new com.damai.gateway.domain.access.SecretReference("vault://secret").toString().contains("vault://secret"));
    }

    @Test
    void trafficModelsEnforceBoundsAndKeepOrderedDimensions() {
        assertEquals(new TokenBucket(10.0, 20, 1), new TokenBucket(10.0, 20, 1));
        List<TrafficDimension> dimensions = new ArrayList<>(List.of(TrafficDimension.ROUTE, TrafficDimension.PRINCIPAL));
        TrafficPolicy policy = new TrafficPolicy("rush", dimensions,
                new TokenBucket(10.0, 20, 1), List.of(new QuotaWindow(Duration.ofMinutes(1), 100)),
                MissingKeyAction.DENY, BackendFailureMode.LOCAL_FALLBACK,
                new LocalConcurrencyPolicy(4, Duration.ZERO, 8));
        dimensions.clear();
        assertEquals(List.of(TrafficDimension.ROUTE, TrafficDimension.PRINCIPAL), policy.dimensions());
        assertThrows(UnsupportedOperationException.class, () -> policy.dimensions().add(TrafficDimension.IP));
        assertThrows(UnsupportedOperationException.class, () -> policy.quotas().clear());
        assertThrows(IllegalArgumentException.class, () -> new TokenBucket(1.0, 1, 2));
        assertThrows(IllegalArgumentException.class, () -> new TrafficPolicy("bad",
                List.of(TrafficDimension.ROUTE, TrafficDimension.ROUTE), new TokenBucket(1, 1, 1), List.of(),
                MissingKeyAction.DENY, BackendFailureMode.FAIL_CLOSED, new LocalConcurrencyPolicy(1, Duration.ZERO, 0)));
        assertInstanceOf(TrafficDecision.class, new TrafficDecision(
                TrafficDecisionType.REJECT, "rush", 0, Duration.ofSeconds(1), "RATE_LIMITED"));
        assertThrows(IllegalArgumentException.class, () -> new TrafficDecision(
                TrafficDecisionType.ALLOW, "rush", 0, Duration.ofSeconds(1), "ALLOWED"));
        assertThrows(IllegalArgumentException.class, () -> new TrafficDecision(
                TrafficDecisionType.DEGRADED_ALLOW, "rush", 0, Duration.ofSeconds(1), "DEGRADED"));
        assertThrows(IllegalArgumentException.class, () -> new TrafficDecision(
                TrafficDecisionType.REJECT, "rush", 0, null, "RATE_LIMITED"));
    }

    @Test
    void resilienceCanaryAndAuditModelsValidateCriticalRanges() {
        assertThrows(IllegalArgumentException.class, () -> new RetryPolicy(
                2, Set.of(HttpMethod.POST), Set.of(503), Set.of(), Duration.ofMillis(10), Duration.ZERO,
                Duration.ofSeconds(1)));
        assertDoesNotThrow(() -> new RetryPolicy(
                2, Set.of(HttpMethod.POST), Set.of(503), Set.of(), Duration.ofMillis(10), Duration.ZERO,
                Duration.ofSeconds(1), true, true));
        assertThrows(IllegalArgumentException.class, () -> new RetryPolicy(
                2, Set.of(HttpMethod.POST), Set.of(503), Set.of(), Duration.ofMillis(10), Duration.ZERO,
                Duration.ofSeconds(1), true, false));
        assertThrows(IllegalArgumentException.class, () -> new RetryPolicy(
                2, Set.of(HttpMethod.POST), Set.of(503), Set.of(), Duration.ofMillis(10), Duration.ZERO,
                Duration.ofSeconds(1), false, true));
        assertThrows(IllegalArgumentException.class, () -> new CanaryPolicy(
                "canary", true, 10_001, Set.of(), Set.of(), Set.of(), List.of(CanaryHashKey.SUBJECT), "salt-v1",
                target("stable"), target("canary"), MissingIdentityAction.STABLE));
        assertDoesNotThrow(() -> new CanaryPolicy(
                "disabled", false, 0, Set.of(), Set.of(), Set.of(), List.of(CanaryHashKey.SUBJECT), "salt-v1",
                target("stable"), target("canary"), MissingIdentityAction.STABLE));
        assertDoesNotThrow(() -> new CanaryPolicy(
                "full", true, 10_000, Set.of(), Set.of(), Set.of(), List.of(CanaryHashKey.SUBJECT), "salt-v1",
                target("stable"), target("canary"), MissingIdentityAction.STABLE));
        assertThrows(IllegalArgumentException.class, () -> new CanaryPolicy(
                "disabled", false, 1, Set.of(), Set.of(), Set.of(), List.of(CanaryHashKey.SUBJECT), "salt-v1",
                target("stable"), target("canary"), MissingIdentityAction.STABLE));
        assertThrows(IllegalArgumentException.class, () -> new CanaryPolicy(
                "negative", true, -1, Set.of(), Set.of(), Set.of(), List.of(CanaryHashKey.SUBJECT), "salt-v1",
                target("stable"), target("canary"), MissingIdentityAction.STABLE));

        Set<String> whitelistSubjects = new HashSet<>(Set.of("subject-1"));
        List<CanaryHashKey> hashKeys = new ArrayList<>(List.of(CanaryHashKey.SUBJECT));
        CanaryPolicy immutablePolicy = new CanaryPolicy(
                "immutable", true, 1, whitelistSubjects, Set.of(), Set.of(), hashKeys, "salt-v1",
                target("stable"), target("canary"), MissingIdentityAction.STABLE);
        whitelistSubjects.add("subject-2");
        hashKeys.add(CanaryHashKey.DEVICE);
        assertEquals(Set.of("subject-1"), immutablePolicy.whitelistSubjects());
        assertEquals(List.of(CanaryHashKey.SUBJECT), immutablePolicy.hashKeyPriority());
        assertThrows(UnsupportedOperationException.class, () -> immutablePolicy.whitelistSubjects().clear());
        assertThrows(UnsupportedOperationException.class, () -> immutablePolicy.hashKeyPriority().clear());

        Map<String, String> attributes = new HashMap<>();
        attributes.put("policyId", "published");
        GatewayAuditEvent event = new GatewayAuditEvent("event", NOW, "trace", "request", "route",
                AuditEventType.SIGNATURE_FAILED, AuditDecisionCode.INVALID_SIGNATURE, PSEUDONYM, PSEUDONYM,
                "channel", 403, 0, "v1", attributes);
        attributes.put("policyId", "mutable-source");

        assertEquals("published", event.safeAttributes().get("policyId"));
        assertThrows(UnsupportedOperationException.class, () -> event.safeAttributes().put("x", "y"));
        assertThrows(IllegalArgumentException.class, () -> new GatewayAuditEvent(
                "event", NOW, "trace", "request", "route", AuditEventType.SIGNATURE_FAILED,
                AuditDecisionCode.INVALID_SIGNATURE, null, null, null, 403, 0, "v1",
                Map.of("note", "secret-under-benign-key")));
        assertThrows(IllegalArgumentException.class, () -> new GatewayAuditEvent(
                "event", NOW, "trace", "request", "route", AuditEventType.SIGNATURE_FAILED,
                AuditDecisionCode.INVALID_SIGNATURE, null, null, null, 403, 0, "v1",
                Map.of("policyId", "line1\nline2")));
        assertThrows(IllegalArgumentException.class,
                () -> new PseudonymousIdentifier("v1", "192.0.2.1"));
        assertFalse(PSEUDONYM.toString().contains(CHECKSUM));
        assertFalse(event.toString().contains(CHECKSUM));
        assertFalse(new com.damai.gateway.domain.traffic.TrafficIdentity(
                "route", "channel", "principal-secret", "device-secret", "192.0.2.1")
                .toString().contains("principal-secret"));
        assertFalse(new com.damai.gateway.domain.traffic.TrafficIdentity(
                "route", "channel", "principal-secret", "device-secret", "192.0.2.1")
                .toString().contains("192.0.2.1"));
    }

    @Test
    void policyModelsRejectValuesBeyondUnifiedHardLimits() {
        assertThrows(IllegalArgumentException.class, () -> new RetryPolicy(
                DomainLimits.MAX_RETRY_ATTEMPTS + 1, Set.of(HttpMethod.GET), Set.of(503), Set.of(),
                Duration.ZERO, Duration.ZERO, Duration.ofSeconds(1)));
        assertThrows(IllegalArgumentException.class, () -> new ResiliencePolicy(
                DomainLimits.MAX_CONNECT_TIMEOUT.plusMillis(1), Duration.ofSeconds(1),
                new CircuitBreakerPolicy(10, 5000, Duration.ofMillis(500), Duration.ofSeconds(5)),
                new RetryPolicy(1, Set.of(HttpMethod.GET), Set.of(503), Set.of(), Duration.ZERO, Duration.ZERO,
                        Duration.ofSeconds(1)),
                FallbackMode.PROBLEM_DETAIL, null));
        assertThrows(IllegalArgumentException.class,
                () -> new TokenBucket(DomainLimits.MAX_TOKEN_REPLENISH_RATE + 1, 10, 1));
        assertThrows(IllegalArgumentException.class, () -> new LocalConcurrencyPolicy(
                1, Duration.ZERO, DomainLimits.MAX_LOCAL_QUEUE + 1));
        assertThrows(IllegalArgumentException.class,
                () -> routeWithUri(URI.create("lb://items?internal=true")));
        assertThrows(IllegalArgumentException.class, () -> new CanaryPolicy(
                "duplicate-key", true, 100, Set.of(), Set.of(), Set.of(),
                List.of(CanaryHashKey.SUBJECT, CanaryHashKey.SUBJECT), "salt-v1",
                target("stable"), target("canary"), MissingIdentityAction.STABLE));
    }

    private static GatewayRoutePolicy route() {
        return route("route", null, null);
    }

    private static GatewayRoutePolicy route(String routeId, String trafficRef, String canaryRef) {
        return new GatewayRoutePolicy(routeId, URI.create("lb://items"), 10, List.of("/items/**"),
                new HashSet<>(Set.of(HttpMethod.GET)), 0, "public", trafficRef, "default", canaryRef,
                new ProtocolPolicy(), new LegacyCompatibility());
    }

    private static GatewayRoutePolicy routeWithUri(URI uri) {
        return new GatewayRoutePolicy("route", uri, 10, List.of("/items/**"), Set.of(HttpMethod.GET), 0,
                "public", null, "default", null, new ProtocolPolicy(), new LegacyCompatibility());
    }

    private static GatewayRoutePolicy routeWithMethod(HttpMethod method) {
        return new GatewayRoutePolicy("route", URI.create("lb://downstream"), 10,
                List.of("/items/**"), Set.of(method), 0, "public", null, "default", null,
                new ProtocolPolicy(), new LegacyCompatibility());
    }

    private static ResiliencePolicy resiliencePolicy() {
        return new ResiliencePolicy(Duration.ofSeconds(1), Duration.ofSeconds(2),
                new CircuitBreakerPolicy(10, 5000, Duration.ofMillis(500), Duration.ofSeconds(5)),
                new RetryPolicy(1, Set.of(HttpMethod.GET), Set.of(502), Set.of(), Duration.ZERO, Duration.ZERO,
                        Duration.ofSeconds(2)), FallbackMode.PROBLEM_DETAIL, null);
    }

    private static com.damai.gateway.domain.traffic.TrafficPolicy trafficPolicy() {
        return new com.damai.gateway.domain.traffic.TrafficPolicy("traffic", List.of(TrafficDimension.ROUTE),
                new TokenBucket(10, 10, 1), List.of(), MissingKeyAction.DENY,
                BackendFailureMode.FAIL_CLOSED, new LocalConcurrencyPolicy(1, Duration.ZERO, 0));
    }

    private static CanaryPolicy canaryPolicy() {
        return new CanaryPolicy("canary", true, 100, Set.of(), Set.of(), Set.of(),
                List.of(CanaryHashKey.SUBJECT), "salt-v1", target("stable"), target("canary"),
                MissingIdentityAction.STABLE);
    }

    private static SecurityPolicy securityPolicy(EncryptionMode responseEncryptionMode) {
        return new SecurityPolicy(AuthenticationMode.PUBLIC, Set.of(), Set.of(), Set.of(),
                com.damai.gateway.domain.access.SignatureMode.NONE, false, EncryptionMode.NONE,
                responseEncryptionMode, false, com.damai.gateway.domain.access.SecurityFailureMode.DENY);
    }

    private static SecurityPolicy publicSecurityPolicy() {
        return securityPolicy(EncryptionMode.NONE);
    }

    private static ReleaseTarget target(String service) {
        return new ReleaseTarget(service, Map.of("version", service));
    }
}
