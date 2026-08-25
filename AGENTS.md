# Codex Repository Instructions

## Source of truth

Before editing code, read in order:

1. `specs/001-production-grade-gateway/BASELINE-OVERRIDE.md`
2. `specs/001-production-grade-gateway/spec.md`
3. `specs/001-production-grade-gateway/clarify.md`
4. `specs/001-production-grade-gateway/plan.md`
5. `specs/001-production-grade-gateway/data-model.md`
6. `specs/001-production-grade-gateway/tasks.md`
7. `specs/001-production-grade-gateway/implementation-handoff.md`

The baseline override wins only for runtime and dependency versions. Functional requirements remain governed by the existing specs.

## Fixed build baseline

- Java 17 only.
- Spring Boot 3.3.0.
- Spring Cloud 2023.0.2.
- Spring Cloud Alibaba 2023.0.1.0.
- Maven 3.9.x through `./mvnw` or `mvnw.cmd`.
- Do not upgrade or downgrade these versions unless the user explicitly changes the baseline.

## Required commands

- Linux/macOS: `./mvnw -B -ntp clean verify`
- Windows: `mvnw.cmd -B -ntp clean verify`
- SBOM: `./mvnw -B -ntp -Psbom clean verify`

Run `clean verify` after every coherent task slice. Never report completion when it fails.

## Scope discipline

- Implement only task IDs explicitly requested by the user.
- Do not implement adjacent features “for completeness.”
- Keep each change reviewable and reversible.
- Do not commit, push, rewrite Git history or change remote configuration unless explicitly asked.
- Preserve existing specs and update task evidence when behavior changes.

## Architecture

Dependency direction:

`interfaces -> application -> domain`

`infrastructure -> application/domain ports`

Rules:

- `domain` is pure Java and must not import Spring, Reactor, Gateway, Redis, Kafka, Nacos or HTTP classes.
- `application` may depend on domain, but not on adapter implementations.
- `interfaces` contains inbound WebFlux/Gateway/management adapters only.
- `infrastructure` contains outbound adapters only.
- Gateway filters must be small, single-purpose and explicitly ordered.
- Do not create fake aggregates or repositories merely to imitate DDD.
- Do not place domain behavior in controllers, filters, configuration classes or Redis scripts.

## Reactive safety

Forbidden in request paths:

- `block()`, `blockOptional()`, `toFuture().get()`, `Future.get()`.
- `Thread.sleep()`.
- `RestTemplate`, blocking OpenFeign, Jedis or synchronous Redis templates.
- Unbounded queues, caches, retry loops or executor pools.
- Request state in `ThreadLocal` or MDC as the source of truth.
- Full aggregation of streaming, SSE, WebSocket or file responses.

Use Reactor cancellation/finalization semantics for resource release. Any CPU-heavy cryptography must have explicit limits and scheduler decisions backed by tests.

## Security

- Default deny.
- Never accept a client-controlled header that disables authentication, signature checks or authorization.
- Strip external internal-identity headers before creating trusted downstream headers.
- Do not log tokens, cookies, nonces, secrets, keys, request bodies or unredacted personal data.
- No credentials, private URLs or secret defaults in Git.
- Nacos discovery locator must remain disabled; only explicit approved routes may be public.
- Retry non-idempotent requests only when the route explicitly allows it and an idempotency key is required.

## Gateway boundary

- This repository is an HTTP API gateway, not a BFF and not a Dubbo proxy.
- Do not add Dubbo, OpenFeign, JDBC, JPA, MyBatis or business-service API dependencies.
- Do not orchestrate order, inventory, payment or ticketing business workflows in the gateway.
- Request-time remote lookups must be justified by the spec; prefer immutable local snapshots refreshed asynchronously.

## Testing

Every behavior change requires the narrowest useful test:

- Domain policy: unit test.
- Filter/handler: `WebTestClient` test.
- Adapter: integration test, preferably Testcontainers where appropriate.
- Package/dependency change: ArchUnit rule.
- Legacy protocol: golden test vector.
- Filter ordering: explicit order test.
- Blocking risk: BlockHound or equivalent evidence.

Do not lower assertions, disable tests or exclude coverage merely to make the build pass.
