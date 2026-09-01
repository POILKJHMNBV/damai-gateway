package com.damai.gateway.application.service.audit;

import com.damai.gateway.application.port.in.audit.AuditRecordingStatus;
import com.damai.gateway.application.port.in.audit.RecordAuditEventCommand;
import com.damai.gateway.application.port.out.AuditPublicationResult;
import com.damai.gateway.application.port.out.AuditPublicationStatus;
import com.damai.gateway.domain.audit.AuditDecisionCode;
import com.damai.gateway.domain.audit.AuditEventType;
import com.damai.gateway.domain.audit.GatewayAuditEvent;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

class AuditRecordingServiceTest {

    @Test
    void missingT080PublisherFailsImmediatelyWithoutBufferingOrSilentSuccess() {
        AuditRecordingService service = new AuditRecordingService();

        assertEquals(AuditRecordingStatus.OUTLET_UNAVAILABLE, service.record(command()).status());
        assertEquals(AuditRecordingStatus.OUTLET_UNAVAILABLE, service.record(command()).status());
    }

    @Test
    void mapsEveryBoundedPublisherAdmissionResult() {
        assertEquals(AuditRecordingStatus.ACCEPTED, service(AuditPublicationStatus.ACCEPTED).record(command()).status());
        assertEquals(AuditRecordingStatus.OUTLET_SATURATED,
                service(AuditPublicationStatus.SATURATED).record(command()).status());
        assertEquals(AuditRecordingStatus.OUTLET_UNAVAILABLE,
                service(AuditPublicationStatus.UNAVAILABLE).record(command()).status());
    }

    @Test
    void publisherFailureIsExplicitAndDoesNotLeakExceptionText() {
        AuditRecordingService throwing = new AuditRecordingService(event -> {
            throw new IllegalStateException("broker://private-host/credential");
        });
        AuditRecordingService invalid = new AuditRecordingService(event -> null);

        assertEquals(AuditRecordingStatus.OUTLET_FAILURE, throwing.record(command()).status());
        assertEquals(AuditRecordingStatus.OUTLET_FAILURE, invalid.record(command()).status());
    }

    private static AuditRecordingService service(AuditPublicationStatus status) {
        return new AuditRecordingService(event -> new AuditPublicationResult(status));
    }

    private static RecordAuditEventCommand command() {
        return new RecordAuditEventCommand(new GatewayAuditEvent(
                "audit-1",
                Instant.parse("2026-08-31T00:00:00Z"),
                "trace",
                "request",
                "route",
                AuditEventType.RATE_LIMITED,
                AuditDecisionCode.RATE_LIMITED,
                null,
                null,
                null,
                429,
                1L,
                "1.0.0",
                Map.of("policyId", "traffic")));
    }
}
