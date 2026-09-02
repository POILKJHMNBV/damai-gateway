# T030 Route Runtime Contract

**Status**: BLOCKED — contract closure is not accepted for candidate implementation  
**Date**: 2026-09-01  
**Scope**: T030 contract closure only; no Java or test implementation

## 1. Definition of Ready chain

`FR-001/FR-003/FR-004/FR-005`
→ `GatewayRuntimeSnapshotQuery` / `GatewayRoutePolicy` provider
→ Spring Gateway `RouteDefinitionLocator` / `RouteDefinitionRouteLocator` consumer
→ proposed `GatewayRouteRefreshNotificationPort` plus infrastructure refresh coordinator
→ T025 persistent snapshot commit and application snapshot CAS
→ Spring Gateway 4.1.4 `CachingRouteLocator` complete route-cache replacement
→ publication, rollback, startup recovery, duplicate/stale revision, concurrent refresh,
mapping failure and refresh failure sequences
→ pure mapping tests + Spring ApplicationContext integration tests +
`RoutePredicateHandlerMapping`/`WebTestClient` externally visible tests
→ T030
→ **HIGH blocker**.

The blocker has two parts:

1. The schema and `GatewayRoutePolicy` currently accept every non-blank string beginning
   with `/`. Spring Framework 6.1.8 `PathPatternParser`, which Spring Cloud Gateway 4.1.4
   invokes while admitting a `Path` predicate, accepts a strictly smaller language.
   Invalid examples such as `/foo/**/bar`, `/foo/{` and `/foo/{*rest}/bar` can therefore
   reach T025's durable commit and application snapshot CAS before T030 first discovers
   that Spring cannot parse them.
2. T025's successful application snapshot installation has no framework-neutral
   notification port. Spring's refresh events carry no revision correlation, so T030
   cannot prove publication, rollback and startup-recovery notification, stale replay
   rejection or concurrent highest-revision visibility without a new application seam
   and a minimal call from the existing snapshot installer.

Both fixes require explicit future authorization to reopen existing production scope.
Until then T030, T031 and T032 remain unimplemented and T030 remains `[ ]`.

## 2. Verified Spring Cloud Gateway 4.1.4 behavior

- `RouteDefinitionLocator.getRouteDefinitions()` returns a `Flux<RouteDefinition>`.
- `RouteDefinitionRouteLocator` reads that Flux and converts every definition. Multiple
  top-level predicate definitions are combined with logical AND.
- `PathRoutePredicateFactory` parses every configured pattern with
  `PathPatternParser.parse`; the patterns inside one Path predicate are evaluated as OR.
- `MethodRoutePredicateFactory` evaluates its configured method array with `anyMatch`.
- `CachingRouteLocator` handles an unscoped `RefreshRoutesEvent` by fetching and sorting
  the complete candidate route list first. Only after successful materialization does its
  synchronized update replace the single `routes` cache entry, after which it publishes a
  successful `RefreshRoutesResultEvent`.
- If full fetch/conversion fails, the old cache entry is not replaced and a failed
  `RefreshRoutesResultEvent` is published. Scoped refresh is forbidden for this contract:
  its error recovery can replace the scoped portion with an empty list while retaining
  non-scoped routes, which is not a complete-table fail-safe swap.
- The framework has no revision fencing. Two unscoped refreshes may complete out of
  order unless the T030 coordinator permits at most one in-flight refresh and coalesces
  pending notifications to the highest observed installed revision.
- `RoutePredicateHandlerMapping` obtains the cached `Route` Flux, evaluates routes in
  sorted order, and chooses the first matching route.

## 3. Normative mapping contract

1. Only `enabled=true` policies produce definitions; one policy produces exactly one
   definition. Empty snapshot, empty routes or all-disabled routes produce an empty table.
2. `routeId`, `uri` and `order` map exactly and deterministically. Definitions are emitted
   in `(order, routeId)` order; no output depends on `Set` iteration order.
3. All `paths` are arguments of one Path predicate, hence OR. Creating multiple Path
   predicates is forbidden because Spring combines top-level predicates with AND.
4. A framework-independent, bounded, deterministic path grammar/compatibility validator
   must reject every pattern Spring 6.1.8 would reject before T025's persistent snapshot
   commit. T030's Spring admission check remains defense in depth, not first validation.
5. Non-empty methods map to one Method predicate in fixed safe order:
   `GET, HEAD, OPTIONS, POST, PUT, PATCH, DELETE`, filtered by membership. Empty methods
   expand to exactly that seven-method list. CONNECT and TRACE never match.
6. `stripPrefix > 0` produces one `StripPrefix` filter with the exact positive part count;
   `stripPrefix = 0` produces no such filter.
7. No default route or Discovery Locator route may be synthesized. Discovery Locator
   remains disabled in every profile and production bean graph.
8. One complete table build calls `GatewayRuntimeSnapshotQuery` exactly once and captures
   the returned immutable snapshot. All definitions in that build carry the same revision.

## 4. Refresh and linearization contract

The future minimal seam is a framework-neutral application outbound port named here as
`GatewayRouteRefreshNotificationPort`. Its interface belongs in `application.port.out`;
the Spring event implementation and refresh coordinator belong in `infrastructure.gateway`.
The `RouteDefinitionLocator` adapter is a Gateway inbound routing adapter and belongs in
`interfaces.routing`. Application and domain code must not import Spring Gateway types.

After a successful T025 application snapshot CAS, and only after that CAS, the application
provider calls the notification port with the installed positive revision. This applies to
publication, explicit rollback and startup recovery. A stale CAS, duplicate revision or
idempotent replay that does not install a new snapshot produces no new notification.
Notification invocation failure is `APPLICATION_PORT_FAILURE`; it does not undo the durable
snapshot commit and must leave the previous Spring route cache intact.

The infrastructure coordinator accepts revisions monotonically, keeps at most one
unscoped refresh in flight, and coalesces all pending notifications to the highest observed
installed revision. The locator captures one snapshot per table build. A successful
`RefreshRoutesResultEvent` advances the coordinator's visible route revision to the exact
in-flight revision; a failed event leaves the visible revision unchanged. If a higher
revision arrived while refresh was in flight, the coordinator immediately starts one more
refresh for the highest pending revision. Stale/duplicate revisions never trigger a
downgrade. Because Spring result events contain no revision, single-flight ownership is the
required correlation mechanism.

There are two distinct linearization facts:

- T025 persistent commit is the durable PUBLISH/ROLLBACK ordering fact; T025's higher-
  revision application snapshot CAS makes that committed snapshot query-visible.
- `CachingRouteLocator`'s complete `routes` cache-entry replacement makes a successfully
  admitted Spring route table request-match-visible. It happens later and must not be
  described as the snapshot commit or application CAS.

During the interval between these facts, requests continue to use the complete old Spring
route table. Mapping/admission/refresh failure must never replace that table with an empty
or partial candidate. An intentionally empty, successfully admitted higher-revision table
is different: its complete cache swap removes all explicit routes.

## 5. Gate 1A field matrices

### 5.1 `GatewayRoutePolicy` → Spring `RouteDefinition`

| Field | Provider validation / normalization | Consumer acceptance | Transformation | Information loss | Failure owner | Boundary vectors | Planned test |
|---|---|---|---|---|---|---|---|
| `enabled` | boolean | only emitted definitions are consumed | false drops whole policy; true maps once | disabled policy details are intentionally absent from runtime routes | INPUT_VALIDATION_FAILURE only if source field invalid | enabled/disabled/all disabled | `mapsEnabledRouteExactlyAndOmitsDisabledRoutes` |
| `routeId` | bounded safe identifier, bundle-unique | non-blank RouteDefinition id | exact | none | INPUT_VALIDATION_FAILURE | min/max/id equality | `mapsEnabledRouteExactlyAndOmitsDisabledRoutes` |
| `uri` | normalized URI; `lb`/`https`, host, no user-info/query/fragment | Route builder URI and downstream scheme handlers | exact `URI` | none | INPUT_VALIDATION_FAILURE; impossible Java type mismatch is FACT/INTERNAL_MAPPING_FAILURE | `lb://items`, `https://api.example.test` | `mapsLbAndHttpsUrisExactly` |
| `order` | bounded integer | integer route order | exact | none | INPUT_VALIDATION_FAILURE | min/zero/max and tie | `emitsRoutesInDeterministicOrder` |
| `paths` | 1..16, <=512 each; **current grammar insufficient** | every value must parse with Spring 6.1.8 PathPattern | one Path predicate containing ordered arguments | none; original patterns retained | INPUT_VALIDATION_FAILURE before commit; unexpected mapping defect is FACT/INTERNAL_MAPPING_FAILURE; Spring rejection is OUTBOUND_ADMISSION_FAILURE | literal, `/**`, variables, multi-path OR, invalid `/**/suffix`, malformed variable | `mapsMultiplePathsAsOneOrPredicate`; future prerequisite `rejectsEveryNonComposablePathBeforeCommit` |
| `methods` | safe enum set; CONNECT/TRACE absent | Method predicate accepts Spring methods | one fixed-order Method predicate; empty expands seven | set iteration order discarded, membership preserved | INPUT_VALIDATION_FAILURE / FACT/INTERNAL_MAPPING_FAILURE | explicit subset, empty, CONNECT, TRACE | `mapsExplicitMethodsInSafeOrder`; `expandsEmptyMethodsAndNeverMatchesConnectOrTrace` |
| `stripPrefix` | 0..10 | StripPrefix accepts non-negative parts | zero omits filter; positive maps once | none | INPUT_VALIDATION_FAILURE / FACT/INTERNAL_MAPPING_FAILURE | 0,1,2,10 | `omitsZeroStripPrefixAndMapsPositiveValue` |

### 5.2 `GatewayRuntimeSnapshotQuery` → `RouteDefinitionLocator` / `RouteLocator`

| Field | Provider validation / normalization | Consumer acceptance | Transformation | Information loss | Failure owner | Boundary vectors | Planned test |
|---|---|---|---|---|---|---|---|
| optional snapshot | empty or one immutable snapshot | Flux may be empty | empty→empty table; present→capture once then map | policy fields unrelated to routing are not copied; snapshot remains available to mapping | APPLICATION_PORT_FAILURE for throw/null contract breach; mapping incompatibility FACT/INTERNAL_MAPPING_FAILURE | empty, empty routes, all disabled, present | `emptySnapshotProducesEmptyTable`; `readsSnapshotExactlyOncePerCompleteTable` |
| revision | positive persisted revision | not interpreted by Spring RouteDefinition | retained as candidate-table/coordinator metadata | not encoded into route identity; no recovery fact lost | FACT/INTERNAL_MAPPING_FAILURE if missing/impossible | N, N+1, rollback higher revision | `completeTableCarriesSingleCapturedRevision` |
| routes | immutable bounded list | complete Flux of valid definitions | stable `(order, routeId)` mapping | non-routing policy fields omitted deliberately | FACT/INTERNAL_MAPPING_FAILURE / OUTBOUND_ADMISSION_FAILURE | mixed enabled, tie order | `emitsRoutesInDeterministicOrder` |

### 5.3 application snapshot installation → Spring refresh trigger

| Field | Provider validation / normalization | Consumer acceptance | Transformation | Information loss | Failure owner | Boundary vectors | Planned test |
|---|---|---|---|---|---|---|---|
| installed revision | emitted only after higher-revision snapshot CAS | proposed port accepts positive revision monotonically | notification to infrastructure coordinator | version/checksum omitted; revision is sufficient to re-query immutable current snapshot | APPLICATION_PORT_FAILURE | publish, rollback higher revision, startup recovery, duplicate/stale | `publicationRollbackAndRecoveryNotifyOnlyAfterSuccessfulInstall`; `staleAndDuplicateInstallsDoNotNotify` |
| notification completion | bounded non-blocking port result | coordinator admission | accepted/coalesced/failed status | no snapshot payload copied across port | APPLICATION_PORT_FAILURE | sync throw, null/failed stage, saturation | `notificationFailurePreservesPreviousRouteTable` |

### 5.4 `RefreshRoutesEvent` → `CachingRouteLocator` → `RefreshRoutesResultEvent`

| Field | Provider validation / normalization | Consumer acceptance | Transformation | Information loss | Failure owner | Boundary vectors | Planned test |
|---|---|---|---|---|---|---|---|
| event scope | coordinator emits unscoped event only | full fetch path | full candidate collect/sort/materialize | none | FACT/INTERNAL_MAPPING_FAILURE if scoped event produced | unscoped; scoped-forbidden regression | `usesOnlyUnscopedRefreshEvents` |
| in-flight revision | positive, single-flight coordinator state | framework event has no revision field | correlated by exactly one outstanding event | event payload omits revision, but coordinator retains it until result | APPLICATION_PORT_FAILURE before event; internal correlation defect FACT/INTERNAL_MAPPING_FAILURE | N then concurrent N+1/N+2 | `coalescesConcurrentNotificationsAndCorrelatesSingleResult` |
| result success/throwable | framework-derived | exactly one result for current in-flight refresh | success advances visible revision; failure retains old | throwable text not propagated to metrics/audit | Spring rejection OUTBOUND_ADMISSION_FAILURE | successful collect, predicate/filter bind failure, async error | `refreshResultAdvancesOnlyOnSuccess`; `refreshFailurePreservesPreviousRouteTable` |

### 5.5 complete new route table → request-visible Gateway route cache

| Field | Provider validation / normalization | Consumer acceptance | Transformation | Information loss | Failure owner | Boundary vectors | Planned test |
|---|---|---|---|---|---|---|---|
| materialized routes | all definitions converted and sorted before swap | one cache entry containing complete materialized signals | synchronized whole-entry replacement | none | OUTBOUND_ADMISSION_FAILURE before swap | N→N+1, empty higher revision, invalid candidate | `replacesRevisionAtomically`; `invalidCandidateNeverReplacesOldCache` |
| visible revision | coordinator advances only after successful result | request mapping reads corresponding cached Flux | observation state update after cache swap | none | FACT/INTERNAL_MAPPING_FAILURE if state/cache diverge | duplicate, stale, rollback, concurrency | `onlyHighestSuccessfullyInstalledRevisionBecomesVisible` |
| request match | cached routes sorted by order | first matching predicate wins | Path OR AND Method; filters applied to matched route | non-matching routes discarded per request | OUTBOUND_ADMISSION_FAILURE only at admission; no external delivery in T030 | old/new disjoint route sets, CONNECT/TRACE | `webTestClientSeesOnlyCompleteOldOrCompleteNewRouteTable` |

## 6. Failure ownership mapping

| Runtime result | Governance classification |
|---|---|
| invalid path/method/source field before snapshot commit | `INPUT_VALIDATION_FAILURE` |
| domain→RouteDefinition impossible mapping/internal type incompatibility | `FACT/INTERNAL_MAPPING_FAILURE` |
| snapshot query failure or notification-port invocation failure | `APPLICATION_PORT_FAILURE` |
| Spring predicate/filter binding or complete-table admission/refresh failure | `OUTBOUND_ADMISSION_FAILURE` |
| external network delivery | N/A; T030 has no `EXTERNAL_DELIVERY_FAILURE` |

Each result maps to exactly one category at the stated boundary. These governance labels
do not rename production decision or metric codes.

## 7. Independent contract acceptance checklist

Before candidate implementation, a fresh session must ignore existing task checkboxes and
prove all of the following from source requirements and Spring 4.1.4 behavior:

- the two HIGH blockers have been resolved by explicitly authorized prerequisite work;
- path provider outputs are a subset of the documented framework-independent grammar and
  every grammar output is accepted by Spring 6.1.8, including boundary/golden vectors;
- the notification port is framework-neutral, invoked after every successful application
  snapshot installation path, and not invoked for stale/duplicate installs;
- all five Gate 1A matrices remain complete and failure ownership is single-valued;
- mapping rules cover enabled/disabled/empty, URI, multi-path OR, methods, safe expansion,
  StripPrefix and deterministic ordering;
- refresh uses only unscoped events, one in-flight refresh, highest-revision coalescing,
  success correlation and old-table retention on all failures;
- production bean graph keeps `interfaces.routing`/`infrastructure.gateway` ownership,
  application/domain free of Spring Gateway types, and Discovery Locator disabled;
- planned tests use concrete method names below and real request matching, not only DTO
  assertions: `mapsEnabledRouteExactlyAndOmitsDisabledRoutes`,
  `emptySnapshotProducesEmptyTable`, `mapsLbAndHttpsUrisExactly`,
  `mapsMultiplePathsAsOneOrPredicate`, `mapsExplicitMethodsInSafeOrder`,
  `expandsEmptyMethodsAndNeverMatchesConnectOrTrace`,
  `omitsZeroStripPrefixAndMapsPositiveValue`, `emitsRoutesInDeterministicOrder`,
  `readsSnapshotExactlyOncePerCompleteTable`, `replacesRevisionAtomically`,
  `rollbackHigherRevisionReplacesCurrentTable`, `startupRecoveryTriggersRefresh`,
  `staleAndDuplicateRevisionsNeverDowngrade`,
  `concurrentRevisionsExposeOnlyHighestInstalledRevision`,
  `pathMappingFailurePreservesPreviousRouteTable`,
  `refreshFailurePreservesPreviousRouteTable`, `discoveryLocatorRemainsDisabled`,
  `constructsProductionRouteRuntimeGraphWithoutExternalCalls`, and
  `webTestClientSeesOnlyCompleteOldOrCompleteNewRouteTable`.

T030 real-infrastructure evidence is N/A: it does not verify Nacos, Redis or Kafka
protocol, atomicity, persistence or delivery and must not connect to external components.

## 8. Minimal blocker remediation and task ownership

No T022/T023/T025 task text or checkbox is changed to assign this work silently. A future user
must explicitly authorize the following prerequisite repair:

1. Reopen T023 (and T022 contract/schema vectors only if the chosen grammar is also
   encoded in JSON Schema) to define and enforce one framework-independent, bounded,
   deterministic path grammar compatible with Spring 6.1.8. The narrowest safe grammar is
   literal path segments plus whole-segment `{variable}`, `*` and a terminal `**`; exact
   grammar and escaping rules require fresh independent contract acceptance.
2. Reopen T025 to invoke that validator before `commitPublication`/`commitRollback`, and
   to call the new framework-neutral notification port only after a higher-revision
   application snapshot CAS for publication, rollback and startup recovery.
3. Then independently accept this contract, implement T030, implement T031 only as the
   `/damai/{service}/**` + `StripPrefix=2` configuration example/proof, and run T032 last.

Fixed Phase 3 order: `T025 → T028 → T029 → T030 → T031 → T032`.
