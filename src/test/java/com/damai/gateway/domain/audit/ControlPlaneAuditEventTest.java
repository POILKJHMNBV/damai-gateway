package com.damai.gateway.domain.audit;

import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ControlPlaneAuditEventTest {

    private static final Instant NOW = Instant.parse("2026-08-31T00:00:00Z");
    private static final String CHECKSUM = "a".repeat(64);

    @Test
    void controlPlaneFactsDoNotExposeRequestStateFields() {
        var fieldNames = java.util.Arrays.stream(ControlPlaneAuditEvent.class.getRecordComponents())
                .map(java.lang.reflect.RecordComponent::getName)
                .toList();

        assertFalse(fieldNames.contains("traceId"));
        assertFalse(fieldNames.contains("requestId"));
        assertFalse(fieldNames.contains("routeId"));
        assertFalse(fieldNames.contains("status"));
        assertFalse(fieldNames.contains("latencyMs"));
        assertFalse(fieldNames.contains("policyVersion"));
        assertFalse(fieldNames.contains("safeAttributes"));
    }

    @Test
    void sourcePublicationRequiresRealMetadataOnlyForCommittedOutcomes() {
        assertDoesNotThrow(() -> sourceEvent(
                AuditEventType.CONFIG_CHANGED,
                AuditDecisionCode.CONFIG_ACTIVATED,
                ControlPlaneAuditOutcome.ACTIVATED,
                "1.2.3",
                CHECKSUM,
                7L));
        assertDoesNotThrow(() -> sourceEvent(
                AuditEventType.CONFIG_REJECTED,
                AuditDecisionCode.CONFIG_REJECTED,
                ControlPlaneAuditOutcome.PUBLICATION_REJECTED,
                null,
                null,
                null));

        assertThrows(IllegalArgumentException.class, () -> sourceEvent(
                AuditEventType.CONFIG_CHANGED,
                AuditDecisionCode.CONFIG_ACTIVATED,
                ControlPlaneAuditOutcome.ACTIVATED,
                null,
                null,
                7L));
        assertThrows(IllegalArgumentException.class, () -> sourceEvent(
                AuditEventType.CONFIG_REJECTED,
                AuditDecisionCode.CONFIG_REJECTED,
                ControlPlaneAuditOutcome.PUBLICATION_REJECTED,
                null,
                null,
                7L));
        assertThrows(IllegalArgumentException.class, () -> sourceEvent(
                AuditEventType.CONFIG_REJECTED,
                AuditDecisionCode.CONFIG_REJECTED,
                ControlPlaneAuditOutcome.PUBLICATION_REJECTED,
                "1.2.3",
                null,
                null));
    }

    @Test
    void eventClassificationIsFixedByOutcome() {
        assertDoesNotThrow(() -> sourceEvent(
                AuditEventType.CONFIG_REJECTED,
                AuditDecisionCode.CONFIG_EMPTY,
                ControlPlaneAuditOutcome.SOURCE_EMPTY,
                null,
                null,
                null));
        assertDoesNotThrow(() -> sourceEvent(
                AuditEventType.DEPENDENCY_FAILURE,
                AuditDecisionCode.DEPENDENCY_FAILURE,
                ControlPlaneAuditOutcome.SOURCE_UNAVAILABLE,
                null,
                null,
                null));
        assertThrows(IllegalArgumentException.class, () -> sourceEvent(
                AuditEventType.CONFIG_CHANGED,
                AuditDecisionCode.CONFIG_ACTIVATED,
                ControlPlaneAuditOutcome.SOURCE_UNAVAILABLE,
                null,
                null,
                null));
    }

    @Test
    void recoveryFactsCannotCarrySourceOrFabricatedPolicyMetadata() {
        assertDoesNotThrow(() -> new ControlPlaneAuditEvent(
                "audit-4",
                NOW,
                AuditEventType.CONFIG_CHANGED,
                AuditDecisionCode.CONFIG_RECOVERED,
                ControlPlaneAuditOperation.STARTUP_RECOVERY,
                ControlPlaneAuditOutcome.RECOVERED,
                null,
                null,
                null,
                null,
                9L));
        assertThrows(IllegalArgumentException.class, () -> new ControlPlaneAuditEvent(
                "audit-5",
                NOW,
                AuditEventType.CONFIG_CHANGED,
                AuditDecisionCode.CONFIG_RECOVERED,
                ControlPlaneAuditOperation.STARTUP_RECOVERY,
                ControlPlaneAuditOutcome.RECOVERED,
                "nacos:gateway:policy",
                1L,
                null,
                null,
                9L));
        assertThrows(IllegalArgumentException.class, () -> new ControlPlaneAuditEvent(
                "audit-6",
                NOW,
                AuditEventType.CONFIG_CHANGED,
                AuditDecisionCode.CONFIG_RECOVERED,
                ControlPlaneAuditOperation.STARTUP_RECOVERY,
                ControlPlaneAuditOutcome.RECOVERED,
                null,
                null,
                "1.2.3",
                CHECKSUM,
                9L));
    }

    @Test
    void diagnosticsAreBoundedAndRedactedFromText() {
        ControlPlaneAuditEvent event = sourceEvent(
                AuditEventType.CONFIG_CHANGED,
                AuditDecisionCode.CONFIG_UNCHANGED,
                ControlPlaneAuditOutcome.UNCHANGED,
                "1.2.3",
                CHECKSUM,
                7L);

        assertFalse(event.toString().contains("nacos:gateway:policy"));
        assertFalse(event.toString().contains("1.2.3"));
        assertFalse(event.toString().contains(CHECKSUM));
        assertThrows(IllegalArgumentException.class, () -> new ControlPlaneAuditEvent(
                "audit-7",
                NOW,
                AuditEventType.CONFIG_REJECTED,
                AuditDecisionCode.CONFIG_REJECTED,
                ControlPlaneAuditOperation.SOURCE_PUBLICATION,
                ControlPlaneAuditOutcome.SOURCE_REJECTED,
                "https://host/config",
                1L,
                null,
                null,
                null));
    }

    private static ControlPlaneAuditEvent sourceEvent(
            AuditEventType eventType,
            AuditDecisionCode decisionCode,
            ControlPlaneAuditOutcome outcome,
            String version,
            String checksum,
            Long revision) {
        return new ControlPlaneAuditEvent(
                "audit-1",
                NOW,
                eventType,
                decisionCode,
                ControlPlaneAuditOperation.SOURCE_PUBLICATION,
                outcome,
                "nacos:gateway:policy",
                3L,
                version,
                checksum,
                revision);
    }
}
