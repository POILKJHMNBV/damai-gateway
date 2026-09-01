package com.damai.gateway.interfaces.config;

import com.damai.gateway.application.port.in.audit.AuditRecordingResult;
import com.damai.gateway.application.port.in.audit.AuditRecordingStatus;
import com.damai.gateway.application.port.in.audit.AuditRecordingUseCase;
import com.damai.gateway.application.port.in.audit.RecordAuditEventCommand;
import com.damai.gateway.application.port.in.routing.ActivationOutcome;
import com.damai.gateway.application.port.in.routing.GatewayRuntimeSnapshotRecoveryResult;
import com.damai.gateway.application.port.in.routing.GatewayRuntimeSnapshotRecoveryStatus;
import com.damai.gateway.application.port.in.routing.GatewayRuntimeSnapshotRecoveryUseCase;
import com.damai.gateway.application.port.in.routing.PublishRoutePolicyCommand;
import com.damai.gateway.application.port.in.routing.RollbackRoutePolicyCommand;
import com.damai.gateway.application.port.in.routing.RoutePolicyActivationResult;
import com.damai.gateway.application.port.in.routing.RoutePolicyCandidate;
import com.damai.gateway.application.port.in.routing.RoutePolicyPublicationResult;
import com.damai.gateway.application.port.in.routing.RoutePolicyPublicationUseCase;
import com.damai.gateway.application.port.in.routing.RoutePolicySourceEvent;
import com.damai.gateway.application.port.in.routing.RoutePolicySourceEventStatus;
import com.damai.gateway.domain.audit.ControlPlaneAuditEvent;
import com.damai.gateway.domain.audit.ControlPlaneAuditOutcome;
import com.damai.gateway.domain.audit.ControlPlaneAuditSourceReference;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

@ExtendWith(OutputCaptureExtension.class)
class RoutePolicySourceEventCoordinatorTest {

    private static final String SOURCE_ID = "nacos:DEFAULT_GROUP:route-policy.json";
    private static final String RAW_JSON = "{\"token\":\"must-not-leak\",\"version\":\"1.2.3\"}";
    private static final String CHECKSUM = "a".repeat(64);
    private static final Instant COMPLETED_AT = Instant.parse("2026-08-31T12:00:00Z");

    @Test
    void availablePassesTheExactCandidateAndGeneratedKeyToPublication() {
        var publication = new PublicationStub(RoutePolicyPublicationResult.inProgress());
        var audit = new AuditStub(AuditRecordingStatus.ACCEPTED);
        var coordinator = coordinator(publication, new RecoveryStub(), audit, new SimpleMeterRegistry());
        var candidate = new RoutePolicyCandidate(RAW_JSON);
        var event = RoutePolicySourceEvent.available(SOURCE_ID, 9, candidate);

        coordinator.onSourceEvent(event);

        assertThat(publication.commands).singleElement().satisfies(command -> {
            assertThat(command.candidate()).isSameAs(candidate);
            assertThat(command.idempotencyKey())
                    .isEqualTo(new SourceEventIdempotencyKeyFactory().create(event).orElseThrow());
        });
        assertThat(audit.commands).isEmpty();
    }

    @Test
    void legalSourceIdsPublishAndCreateValidAuditFacts() {
        for (String sourceId : new String[] {"/", "@", "来源", "x", "x".repeat(256)}) {
            var publication = new PublicationStub(completed(ActivationOutcome.ACTIVATED));
            var audit = new AuditStub(AuditRecordingStatus.ACCEPTED);
            var coordinator = coordinator(publication, new RecoveryStub(), audit, new SimpleMeterRegistry());
            var event = RoutePolicySourceEvent.available(
                    sourceId, 1, new RoutePolicyCandidate(RAW_JSON));

            coordinator.onSourceEvent(event);

            assertThat(publication.commands).hasSize(1);
            assertThat(audit.commands).singleElement().satisfies(command -> {
                var fact = (ControlPlaneAuditEvent) command.event();
                assertThat(fact.sourceReference()).isInstanceOf(ControlPlaneAuditSourceReference.class);
                assertThat(fact.sourceReference().value()).startsWith("source:v1:");
                assertThat(fact.sourceReference().value()).doesNotContain(sourceId);
            });
        }
    }

    @Test
    void sequenceDoesNotChangePublicationKeyOrAuditSourceReference() {
        var first = RoutePolicySourceEvent.available(SOURCE_ID, 1, new RoutePolicyCandidate(RAW_JSON));
        var later = RoutePolicySourceEvent.available(SOURCE_ID, Long.MAX_VALUE, new RoutePolicyCandidate(RAW_JSON));
        var firstAudit = new AuditStub(AuditRecordingStatus.ACCEPTED);
        var laterAudit = new AuditStub(AuditRecordingStatus.ACCEPTED);

        coordinator(new PublicationStub(completed(ActivationOutcome.ACTIVATED)), new RecoveryStub(),
                firstAudit, new SimpleMeterRegistry()).onSourceEvent(first);
        coordinator(new PublicationStub(completed(ActivationOutcome.ACTIVATED)), new RecoveryStub(),
                laterAudit, new SimpleMeterRegistry()).onSourceEvent(later);

        assertThat(new SourceEventIdempotencyKeyFactory().create(first))
                .isEqualTo(new SourceEventIdempotencyKeyFactory().create(later));
        assertThat(firstAudit.commands).singleElement().satisfies(command ->
                assertThat(((ControlPlaneAuditEvent) command.event()).sourceReference())
                        .isEqualTo(((ControlPlaneAuditEvent) laterAudit.commands.get(0).event()).sourceReference()));
    }

    @Test
    void eventsWithoutCandidateNeverPublishAndMapToTheirFixedAuditOutcomes() {
        var publication = new PublicationStub(RoutePolicyPublicationResult.inProgress());
        var audit = new AuditStub(AuditRecordingStatus.ACCEPTED);
        var registry = new SimpleMeterRegistry();
        var coordinator = coordinator(publication, new RecoveryStub(), audit, registry);

        coordinator.onSourceEvent(withoutCandidate(RoutePolicySourceEventStatus.EMPTY, 1));
        coordinator.onSourceEvent(withoutCandidate(RoutePolicySourceEventStatus.REJECTED, 2));
        coordinator.onSourceEvent(withoutCandidate(RoutePolicySourceEventStatus.UNAVAILABLE, 3));

        assertThat(publication.commands).isEmpty();
        assertThat(audit.outcomes()).containsExactly(
                ControlPlaneAuditOutcome.SOURCE_EMPTY,
                ControlPlaneAuditOutcome.SOURCE_REJECTED,
                ControlPlaneAuditOutcome.SOURCE_UNAVAILABLE);
        assertThat(registry.find(RoutePolicySourceEventCoordinator.SOURCE_OBSERVATION_METRIC).counters())
                .hasSize(3);
    }

    @Test
    void publicationInProgressSuccessRejectionConflictAndDependencyFailureAreObserved() {
        assertPublicationObservation(RoutePolicyPublicationResult.inProgress(), "IN_PROGRESS", null);
        assertPublicationObservation(completed(ActivationOutcome.ACTIVATED), "ACTIVATED",
                ControlPlaneAuditOutcome.ACTIVATED);
        assertPublicationObservation(completed(ActivationOutcome.UNCHANGED), "UNCHANGED",
                ControlPlaneAuditOutcome.UNCHANGED);
        assertPublicationObservation(completed(ActivationOutcome.REJECTED), "REJECTED",
                ControlPlaneAuditOutcome.PUBLICATION_REJECTED);
        assertPublicationObservation(completed(ActivationOutcome.CONFLICT), "CONFLICT",
                ControlPlaneAuditOutcome.PUBLICATION_REJECTED);
        assertPublicationObservation(completed(ActivationOutcome.SOURCE_UNAVAILABLE), "SOURCE_UNAVAILABLE",
                ControlPlaneAuditOutcome.PUBLICATION_FAILED);
        assertPublicationObservation(completed(ActivationOutcome.ROLLED_BACK), "ROLLED_BACK",
                ControlPlaneAuditOutcome.PUBLICATION_FAILED);
    }

    @Test
    void synchronousNullStageAndAsynchronousPublicationFailuresAreBoundedlyObserved() {
        for (var mode : FailureMode.values()) {
            var registry = new SimpleMeterRegistry();
            var audit = new AuditStub(AuditRecordingStatus.ACCEPTED);
            var coordinator = coordinator(new FailingPublication(mode), new RecoveryStub(), audit, registry);

            coordinator.onSourceEvent(available(1));

            assertThat(counter(registry, RoutePolicySourceEventCoordinator.SOURCE_OBSERVATION_METRIC,
                    "status", "AVAILABLE", "outcome", "FAILURE")).isEqualTo(1.0);
            assertThat(audit.outcomes()).containsExactly(ControlPlaneAuditOutcome.PUBLICATION_FAILED);
        }
    }

    @Test
    void delayedPublicationFailureDoesNotBlockAndIsObservedAfterCompletion() {
        var pending = new CompletableFuture<RoutePolicyPublicationResult>();
        var registry = new SimpleMeterRegistry();
        var audit = new AuditStub(AuditRecordingStatus.ACCEPTED);
        var coordinator = coordinator(new PendingPublication(pending), new RecoveryStub(), audit, registry);

        // 未完成的异步端口不能阻塞来源事件线程；完成前也不得提前制造失败事实。
        assertTimeoutPreemptively(Duration.ofSeconds(1), () -> coordinator.onSourceEvent(available(1)));
        assertThat(registry.find(RoutePolicySourceEventCoordinator.SOURCE_OBSERVATION_METRIC).counters())
                .isEmpty();
        assertThat(audit.commands).isEmpty();

        pending.completeExceptionally(new IllegalStateException("secret delayed publication failure"));

        assertThat(counter(registry, RoutePolicySourceEventCoordinator.SOURCE_OBSERVATION_METRIC,
                "status", "AVAILABLE", "outcome", "FAILURE")).isEqualTo(1.0);
        assertThat(audit.outcomes()).containsExactly(ControlPlaneAuditOutcome.PUBLICATION_FAILED);
    }

    @Test
    void startupRecoveryOnlyDelegatesAndObservesTheCompleteStatusMatrix() {
        for (var status : GatewayRuntimeSnapshotRecoveryStatus.values()) {
            var registry = new SimpleMeterRegistry();
            var audit = new AuditStub(AuditRecordingStatus.ACCEPTED);
            var recovery = new RecoveryStub(status == GatewayRuntimeSnapshotRecoveryStatus.RECOVERED
                    ? GatewayRuntimeSnapshotRecoveryResult.recovered(41)
                    : GatewayRuntimeSnapshotRecoveryResult.notRecovered(status));
            var coordinator = coordinator(
                    new PublicationStub(RoutePolicyPublicationResult.inProgress()), recovery, audit, registry);

            coordinator.recoverOnApplicationReady();

            assertThat(recovery.calls).isEqualTo(1);
            assertThat(counter(registry, RoutePolicySourceEventCoordinator.RECOVERY_OBSERVATION_METRIC,
                    "outcome", status.name())).isEqualTo(1.0);
            switch (status) {
                case RECOVERED -> assertThat(audit.outcomes()).containsExactly(ControlPlaneAuditOutcome.RECOVERED);
                case INVALID -> assertThat(audit.outcomes())
                        .containsExactly(ControlPlaneAuditOutcome.RECOVERY_REJECTED);
                case STORE_UNAVAILABLE -> assertThat(audit.outcomes())
                        .containsExactly(ControlPlaneAuditOutcome.RECOVERY_FAILED);
                case EMPTY, STALE -> assertThat(audit.commands).isEmpty();
            }
        }
    }

    @Test
    void springApplicationReadyEventTriggersRecoveryWithoutARecoveryPublication() {
        var recovery = new RecoveryStub();
        var publication = new PublicationStub(RoutePolicyPublicationResult.inProgress());
        try (var context = new AnnotationConfigApplicationContext()) {
            context.registerBean(RoutePolicySourceEventCoordinator.class, () -> coordinator(
                    publication, recovery, new AuditStub(AuditRecordingStatus.ACCEPTED),
                    new SimpleMeterRegistry()));
            context.refresh();

            context.publishEvent(new ApplicationReadyEvent(
                    new SpringApplication(Object.class), new String[0], context, Duration.ZERO));

            assertThat(recovery.calls).isEqualTo(1);
            assertThat(publication.commands).isEmpty();
        }
    }

    @Test
    void recoverySynchronousNullStageAndAsynchronousFailuresAreBoundedlyObserved() {
        for (var mode : FailureMode.values()) {
            var registry = new SimpleMeterRegistry();
            var audit = new AuditStub(AuditRecordingStatus.ACCEPTED);
            var coordinator = coordinator(
                    new PublicationStub(RoutePolicyPublicationResult.inProgress()),
                    new FailingRecovery(mode), audit, registry);

            coordinator.recoverOnApplicationReady();

            assertThat(counter(registry, RoutePolicySourceEventCoordinator.RECOVERY_OBSERVATION_METRIC,
                    "outcome", "FAILURE")).isEqualTo(1.0);
            assertThat(audit.outcomes()).containsExactly(ControlPlaneAuditOutcome.RECOVERY_FAILED);
        }
    }

    @Test
    void delayedRecoveryFailureDoesNotBlockAndIsObservedAfterCompletion() {
        var pending = new CompletableFuture<GatewayRuntimeSnapshotRecoveryResult>();
        var registry = new SimpleMeterRegistry();
        var audit = new AuditStub(AuditRecordingStatus.ACCEPTED);
        var coordinator = coordinator(
                new PublicationStub(RoutePolicyPublicationResult.inProgress()),
                () -> pending,
                audit,
                registry);

        // Spring ready 监听器只注册完成观察，不等待存储恢复结束。
        assertTimeoutPreemptively(Duration.ofSeconds(1), coordinator::recoverOnApplicationReady);
        assertThat(registry.find(RoutePolicySourceEventCoordinator.RECOVERY_OBSERVATION_METRIC).counters())
                .isEmpty();
        assertThat(audit.commands).isEmpty();

        pending.completeExceptionally(new IllegalStateException("secret delayed recovery failure"));

        assertThat(counter(registry, RoutePolicySourceEventCoordinator.RECOVERY_OBSERVATION_METRIC,
                "outcome", "FAILURE")).isEqualTo(1.0);
        assertThat(audit.outcomes()).containsExactly(ControlPlaneAuditOutcome.RECOVERY_FAILED);
    }

    @Test
    void auditUnavailableSaturatedFailureAndExceptionNeverHideTheSourceResult() {
        for (var status : new AuditRecordingStatus[] {
                AuditRecordingStatus.OUTLET_UNAVAILABLE,
                AuditRecordingStatus.OUTLET_SATURATED,
                AuditRecordingStatus.OUTLET_FAILURE
        }) {
            var registry = new SimpleMeterRegistry();
            var publication = new PublicationStub(completed(ActivationOutcome.ACTIVATED));
            coordinator(publication, new RecoveryStub(), new AuditStub(status), registry)
                    .onSourceEvent(available(1));

            assertThat(publication.commands).hasSize(1);
            assertThat(counter(registry, RoutePolicySourceEventCoordinator.AUDIT_OBSERVATION_METRIC,
                    "status", status.name())).isEqualTo(1.0);
        }

        var registry = new SimpleMeterRegistry();
        var publication = new PublicationStub(completed(ActivationOutcome.ACTIVATED));
        coordinator(publication, new RecoveryStub(), command -> {
            throw new IllegalStateException("broker://internal must-not-leak");
        }, registry).onSourceEvent(available(2));
        assertThat(publication.commands).hasSize(1);
        assertThat(counter(registry, RoutePolicySourceEventCoordinator.AUDIT_OBSERVATION_METRIC,
                "status", AuditRecordingStatus.OUTLET_FAILURE.name())).isEqualTo(1.0);
    }

    @Test
    void nullAuditResultMapsToOutletFailureAfterFactConstruction() {
        var registry = new SimpleMeterRegistry();
        var publication = new PublicationStub(completed(ActivationOutcome.ACTIVATED));
        var auditCalls = new int[] {0};

        coordinator(publication, new RecoveryStub(), command -> {
            auditCalls[0]++;
            return null;
        }, registry).onSourceEvent(available(3));

        assertThat(publication.commands).hasSize(1);
        assertThat(auditCalls[0]).isEqualTo(1);
        assertThat(counter(registry, RoutePolicySourceEventCoordinator.AUDIT_OBSERVATION_METRIC,
                "status", AuditRecordingStatus.OUTLET_FAILURE.name())).isEqualTo(1.0);
    }

    @Test
    void mappingFailureUsesFactMappingFailureAndDoesNotCallAuditOutlet() {
        var registry = new SimpleMeterRegistry();
        var publication = new PublicationStub(completed(ActivationOutcome.ACTIVATED));
        var audit = new AuditStub(AuditRecordingStatus.ACCEPTED);
        var coordinator = coordinator(
                publication,
                new RecoveryStub(),
                audit,
                registry,
                sourceId -> {
                    throw new IllegalStateException("mapping failure must not leak");
                });

        coordinator.onSourceEvent(available(1));

        assertThat(publication.commands).hasSize(1);
        assertThat(audit.commands).isEmpty();
        assertThat(counter(registry, RoutePolicySourceEventCoordinator.AUDIT_OBSERVATION_METRIC,
                "status", RoutePolicySourceEventCoordinator.FACT_MAPPING_FAILURE)).isEqualTo(1.0);
        assertThat(counter(registry, RoutePolicySourceEventCoordinator.AUDIT_OBSERVATION_METRIC,
                "status", AuditRecordingStatus.OUTLET_FAILURE.name())).isZero();
        assertThat(counter(registry, RoutePolicySourceEventCoordinator.SOURCE_OBSERVATION_METRIC,
                "status", "AVAILABLE", "outcome", ActivationOutcome.ACTIVATED.name())).isEqualTo(1.0);
    }

    @Test
    void logsMetricsAndAuditNeverContainRawJsonOrHighCardinalityTags(CapturedOutput output) {
        var registry = new SimpleMeterRegistry();
        var audit = new AuditStub(AuditRecordingStatus.OUTLET_UNAVAILABLE);
        coordinator(new PublicationStub(completed(ActivationOutcome.ACTIVATED)), new RecoveryStub(), audit, registry)
                .onSourceEvent(available(17));

        assertThat(output.getAll()).doesNotContain(RAW_JSON, "must-not-leak", CHECKSUM, SOURCE_ID);
        assertThat(audit.commands).singleElement().satisfies(command -> {
            assertThat(command.event()).isInstanceOf(ControlPlaneAuditEvent.class);
            assertThat(command.event().toString()).doesNotContain(RAW_JSON, "must-not-leak", CHECKSUM, SOURCE_ID);
        });
        assertThat(registry.getMeters()).allSatisfy(meter -> {
            assertThat(meter.getId().getTags()).extracting(tag -> tag.getKey())
                    .doesNotContain("sourceId", "sourceReference", "version", "checksum", "exception");
            assertThat(meter.getId().getTags()).extracting(tag -> tag.getValue())
                    .doesNotContain(SOURCE_ID, CHECKSUM, RAW_JSON);
            assertThat(meter.getId().getTags()).extracting(tag -> tag.getValue())
                    .noneMatch(value -> value.startsWith("source:v1:"));
        });
    }

    private static void assertPublicationObservation(
            RoutePolicyPublicationResult result, String expectedOutcome, ControlPlaneAuditOutcome expectedAudit) {
        var registry = new SimpleMeterRegistry();
        var audit = new AuditStub(AuditRecordingStatus.ACCEPTED);
        coordinator(new PublicationStub(result), new RecoveryStub(), audit, registry).onSourceEvent(available(1));

        assertThat(counter(registry, RoutePolicySourceEventCoordinator.SOURCE_OBSERVATION_METRIC,
                "status", "AVAILABLE", "outcome", expectedOutcome)).isEqualTo(1.0);
        if (expectedAudit == null) {
            assertThat(audit.commands).isEmpty();
        } else {
            assertThat(audit.outcomes()).containsExactly(expectedAudit);
            assertThat(counter(registry, RoutePolicySourceEventCoordinator.AUDIT_OBSERVATION_METRIC,
                    "status", AuditRecordingStatus.ACCEPTED.name())).isEqualTo(1.0);
        }
    }

    private static RoutePolicyPublicationResult completed(ActivationOutcome outcome) {
        boolean success = outcome == ActivationOutcome.ACTIVATED
                || outcome == ActivationOutcome.ROLLED_BACK
                || outcome == ActivationOutcome.UNCHANGED;
        return RoutePolicyPublicationResult.completed(new RoutePolicyActivationResult(
                outcome,
                success ? "1.2.3" : null,
                success ? CHECKSUM : null,
                success ? 37L : null,
                "SAFE_DECISION",
                COMPLETED_AT));
    }

    private static RoutePolicySourceEvent available(long sequence) {
        return RoutePolicySourceEvent.available(SOURCE_ID, sequence, new RoutePolicyCandidate(RAW_JSON));
    }

    private static RoutePolicySourceEvent withoutCandidate(RoutePolicySourceEventStatus status, long sequence) {
        return RoutePolicySourceEvent.withoutCandidate(SOURCE_ID, sequence, status);
    }

    private static RoutePolicySourceEventCoordinator coordinator(
            RoutePolicyPublicationUseCase publication,
            GatewayRuntimeSnapshotRecoveryUseCase recovery,
            AuditRecordingUseCase audit,
            SimpleMeterRegistry registry) {
        return new RoutePolicySourceEventCoordinator(
                publication, recovery, audit, registry, new SourceEventIdempotencyKeyFactory());
    }

    private static RoutePolicySourceEventCoordinator coordinator(
            RoutePolicyPublicationUseCase publication,
            GatewayRuntimeSnapshotRecoveryUseCase recovery,
            AuditRecordingUseCase audit,
            SimpleMeterRegistry registry,
            java.util.function.Function<String, ControlPlaneAuditSourceReference> sourceReferenceFactory) {
        return new RoutePolicySourceEventCoordinator(
                publication, recovery, audit, registry, new SourceEventIdempotencyKeyFactory(),
                sourceReferenceFactory);
    }

    private static double counter(SimpleMeterRegistry registry, String name, String... tags) {
        Counter counter = registry.find(name).tags(tags).counter();
        return counter == null ? 0.0 : counter.count();
    }

    private enum FailureMode {
        SYNCHRONOUS,
        NULL_STAGE,
        ASYNCHRONOUS
    }

    private static final class PublicationStub implements RoutePolicyPublicationUseCase {
        private final RoutePolicyPublicationResult result;
        private final List<PublishRoutePolicyCommand> commands = new ArrayList<>();

        private PublicationStub(RoutePolicyPublicationResult result) {
            this.result = result;
        }

        @Override
        public CompletionStage<RoutePolicyPublicationResult> publish(PublishRoutePolicyCommand command) {
            commands.add(command);
            return CompletableFuture.completedFuture(result);
        }

        @Override
        public CompletionStage<RoutePolicyPublicationResult> rollback(RollbackRoutePolicyCommand command) {
            throw new AssertionError("source coordination must never call rollback");
        }
    }

    private static final class FailingPublication implements RoutePolicyPublicationUseCase {
        private final FailureMode mode;

        private FailingPublication(FailureMode mode) {
            this.mode = mode;
        }

        @Override
        public CompletionStage<RoutePolicyPublicationResult> publish(PublishRoutePolicyCommand command) {
            return switch (mode) {
                case SYNCHRONOUS -> throw new IllegalStateException("secret failure text");
                case NULL_STAGE -> null;
                case ASYNCHRONOUS -> CompletableFuture.failedFuture(
                        new IllegalStateException("secret async failure text"));
            };
        }

        @Override
        public CompletionStage<RoutePolicyPublicationResult> rollback(RollbackRoutePolicyCommand command) {
            throw new AssertionError("source coordination must never call rollback");
        }
    }

    private static final class PendingPublication implements RoutePolicyPublicationUseCase {
        private final CompletionStage<RoutePolicyPublicationResult> pending;

        private PendingPublication(CompletionStage<RoutePolicyPublicationResult> pending) {
            this.pending = pending;
        }

        @Override
        public CompletionStage<RoutePolicyPublicationResult> publish(PublishRoutePolicyCommand command) {
            return pending;
        }

        @Override
        public CompletionStage<RoutePolicyPublicationResult> rollback(RollbackRoutePolicyCommand command) {
            throw new AssertionError("source coordination must never call rollback");
        }
    }

    private static class RecoveryStub implements GatewayRuntimeSnapshotRecoveryUseCase {
        private final GatewayRuntimeSnapshotRecoveryResult result;
        private int calls;

        private RecoveryStub() {
            this(GatewayRuntimeSnapshotRecoveryResult.notRecovered(GatewayRuntimeSnapshotRecoveryStatus.EMPTY));
        }

        private RecoveryStub(GatewayRuntimeSnapshotRecoveryResult result) {
            this.result = result;
        }

        @Override
        public CompletionStage<GatewayRuntimeSnapshotRecoveryResult> recoverLastKnownGood() {
            calls++;
            return CompletableFuture.completedFuture(result);
        }
    }

    private static final class FailingRecovery implements GatewayRuntimeSnapshotRecoveryUseCase {
        private final FailureMode mode;

        private FailingRecovery(FailureMode mode) {
            this.mode = mode;
        }

        @Override
        public CompletionStage<GatewayRuntimeSnapshotRecoveryResult> recoverLastKnownGood() {
            return switch (mode) {
                case SYNCHRONOUS -> throw new IllegalStateException("secret recovery failure");
                case NULL_STAGE -> null;
                case ASYNCHRONOUS -> CompletableFuture.failedFuture(
                        new IllegalStateException("secret async recovery failure"));
            };
        }
    }

    private static final class AuditStub implements AuditRecordingUseCase {
        private final AuditRecordingStatus status;
        private final List<RecordAuditEventCommand> commands = new ArrayList<>();

        private AuditStub(AuditRecordingStatus status) {
            this.status = status;
        }

        @Override
        public AuditRecordingResult record(RecordAuditEventCommand command) {
            commands.add(command);
            return new AuditRecordingResult(status);
        }

        private List<ControlPlaneAuditOutcome> outcomes() {
            return commands.stream()
                    .map(RecordAuditEventCommand::event)
                    .map(ControlPlaneAuditEvent.class::cast)
                    .map(ControlPlaneAuditEvent::outcome)
                    .toList();
        }
    }
}
