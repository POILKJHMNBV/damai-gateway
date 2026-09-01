package com.damai.gateway.domain.audit;

import com.damai.gateway.application.port.in.routing.RoutePolicyCandidate;
import com.damai.gateway.application.port.in.routing.RoutePolicySourceEvent;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ControlPlaneAuditSourceReferenceTest {

    private static final String GOLDEN_SOURCE_ID = "nacos:DEFAULT_GROUP:route-policy.json";

    @Test
    void matchesControlPlaneAuditSourceReferenceGoldenVector() {
        assertThat(ControlPlaneAuditSourceReference.fromSourceId(GOLDEN_SOURCE_ID).value())
                .isEqualTo("source:v1:b64cdd118a6bc8dd59c8cb8f8b97a604a013feab7f2b97b4825dcaccbb7b4181");
    }

    @Test
    void auditReferenceMappingIsTotalForAllLegalSourceIds() {
        var sourceIds = java.util.List.of(
                "/",
                "@",
                "中",
                "x",
                "ü/来源@A",
                "x".repeat(256));

        for (String sourceId : sourceIds) {
            var event = RoutePolicySourceEvent.available(
                    sourceId, 1, new RoutePolicyCandidate("{}"));

            assertThatCode(() -> ControlPlaneAuditSourceReference.fromSourceId(event.sourceId()))
                    .doesNotThrowAnyException();
        }
    }

    @Test
    void sameSourceIdIsStableAndDifferentSourceIdChangesTheReference() {
        assertThat(ControlPlaneAuditSourceReference.fromSourceId("/"))
                .isEqualTo(ControlPlaneAuditSourceReference.fromSourceId("/"));
        assertThat(ControlPlaneAuditSourceReference.fromSourceId("/"))
                .isNotEqualTo(ControlPlaneAuditSourceReference.fromSourceId("@"));
        assertThat(ControlPlaneAuditSourceReference.fromSourceId("中"))
                .isNotEqualTo(ControlPlaneAuditSourceReference.fromSourceId("中 "));
    }

    @Test
    void referenceNeverContainsRawSourceId() {
        var sourceId = "Unicode/来源@" + "x".repeat(20);

        assertThat(ControlPlaneAuditSourceReference.fromSourceId(sourceId).value())
                .doesNotContain(sourceId, "Unicode", "来源");
    }

    @Test
    void sourceReferenceFormatAndBoundsAreStrict() {
        assertThatThrownBy(() -> ControlPlaneAuditSourceReference.fromSourceId(""))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ControlPlaneAuditSourceReference.fromSourceId("x".repeat(257)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ControlPlaneAuditSourceReference("source:v1:" + "A".repeat(64)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(ControlPlaneAuditSourceReference.fromSourceId("x".repeat(256)).value())
                .startsWith(ControlPlaneAuditSourceReference.EXTERNAL_PREFIX);
    }
}
