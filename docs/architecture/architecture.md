# Gateway architecture baseline

## Status and scope

This document records the Phase 1 boundaries that future tasks must follow. At this point the repository is a buildable Spring Cloud Gateway scaffold. It does not yet contain business routes, authentication, signature or encryption logic, traffic governance, dynamic policy activation, audit publishing, management APIs, or deployment assets.

## Package boundaries and dependency direction

```text
interfaces  -> application -> domain
infrastructure -> application/domain ports
bootstrap wires framework components and adapters
```

- `domain`: pure Java policy and decision models. It cannot depend on Spring, Reactor, Gateway, Redis, Kafka, Nacos or HTTP APIs.
- `application.port.in.<capability>`: inbound use-case interfaces and their command/query/result/value-object contracts. Current capabilities are `routing`, `access`, `traffic`, `release` and `audit`; six inbound use-case interfaces are defined across them.
- `application.port.out`: the nine T017 outbound ports and their pure-Java boundary value objects. Commands, queries and results must not be placed here.
- `application.service`: reserved for concrete application-service implementations; T018 leaves only `package-info.java` and creates no `ServiceImpl`, `Manager` or fixed-value stub.
- `application`: may depend on domain but cannot depend on infrastructure implementations.
- `interfaces`: future inbound WebFlux, Gateway and management adapters.
- `infrastructure`: future outbound Nacos, Redis, Kafka, HTTP, security and observability adapters.
- `bootstrap`: application startup and dependency assembly only.

ArchUnit checks enforce the currently applicable dependency and blocking-API rules.

The default Spring profile is `local`; `real-infra` must be activated explicitly. Its tracked
local-VM endpoints and development credentials are never defaults for ordinary startup, tests,
production profiles or deployment assets.

The application contract layout is:

```text
application/
├── port/
│   ├── in/
│   │   ├── routing/
│   │   ├── access/
│   │   ├── traffic/
│   │   ├── release/
│   │   └── audit/
│   └── out/
└── service/
```

## Control plane and data plane

The planned control plane receives versioned route/policy bundles, validates them and atomically publishes immutable runtime snapshots. Nacos Config and protected management operations are future control-plane adapters. None of that publication behavior is implemented in Phase 1.

The planned data plane resolves one approved snapshot per request and applies routing and gateway filters without request-time blocking calls. No business Route or `lb://` forwarding path is implemented in Phase 1; route generation and forwarding evidence belong to T030–T032.

## Trust boundaries

```text
untrusted client
    -> CDN/WAF/Ingress or trusted proxy boundary
    -> gateway HTTP boundary
    -> authenticated and policy-controlled internal identity boundary
    -> approved downstream HTTP services

gateway -> Nacos / Redis / Kafka / IdP / credential service / OTLP
```

Client headers, tokens, addresses and bodies are untrusted. Future filters must remove client-supplied internal identity headers before authentication and recreate only trusted downstream identity. Discovery Locator remains disabled so registry membership cannot automatically create public routes. Secrets and real endpoint values must come from the environment or a secret provider.

## Planned filter order

The following order is a design constraint, not an implementation claim:

1. `RequestIdAndTraceFilter`
2. `TrustedProxyAndHeaderSanitizationFilter`
3. framework CORS/preflight handling
4. `RequestBoundaryFilter`
5. `RoutePolicyResolutionFilter`
6. `ChannelContextFilter`
7. `ReplayProtectionFilter`
8. `RequestSignatureFilter`
9. `RequestDecryptionFilter`
10. Spring Security authentication and authorization
11. `TrafficGovernanceFilter`
12. `CanaryRoutingFilter`
13. `TrustedIdentityPropagationFilter`
14. route timeout/circuit-breaker/retry/cache filters
15. `ResponseEncryptionFilter`
16. `SecurityHeadersFilter`
17. `AccessLogAndMetricsFilter`
18. `AuditEventFilter`

Response post-processing runs in reverse Reactor-chain order. Later tasks must define explicit order constants and tests before claiming this sequence is implemented.

## Reactive constraints

- Production request paths cannot use Reactor blocking terminals, `Future.get`, `Thread.sleep`, blocking Feign, `RestTemplate`, Jedis, synchronous Redis templates or blocking semaphore acquisition.
- Request state cannot use ordinary `ThreadLocal` or MDC as its source of truth.
- Streaming, SSE, WebSocket and file responses cannot be fully aggregated.
- Queues, caches, retries and executors require explicit limits.
- Cancellation and finalization must release resources.
- Blocking calls are permitted only in test utilities such as the opt-in real-infrastructure smoke test and are excluded from the production ArchUnit rule.

## Deferred deployment scope

Dockerfiles, container images, Kubernetes/Helm manifests, probes, NetworkPolicy, HPA, PDB and deployment workflows remain deferred to T110–T120. The Phase 1 GitHub Actions workflow runs only the ordinary Maven verification and does not claim deployment readiness.
