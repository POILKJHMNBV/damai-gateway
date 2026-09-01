package com.damai.gateway.interfaces.config;

import com.damai.gateway.application.port.in.routing.RoutePolicyCandidate;
import com.damai.gateway.application.port.in.routing.RoutePolicySourceEvent;
import com.damai.gateway.application.port.in.routing.RoutePolicySourceEventStatus;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class SourceEventIdempotencyKeyFactoryTest {

    private static final String SOURCE_ID = "nacos:DEFAULT_GROUP:damai-gateway-route-policy.json";
    private static final String RAW_JSON = "{\"version\":\"1.2.3\",\"name\":\"路线 A\"}\n";

    @Test
    void matchesSourceEventV1GoldenVector() {
        var event = RoutePolicySourceEvent.available(SOURCE_ID, 7, new RoutePolicyCandidate(RAW_JSON));

        assertThat(new SourceEventIdempotencyKeyFactory().create(event).orElseThrow().value())
                .isEqualTo("1813cdd2e451065be3aca1aaab8048c698188c5e252020543d32c64691cca319");
    }

    @Test
    void remainsStableAcrossInstancesAndExcludesSequence() {
        var first = RoutePolicySourceEvent.available(SOURCE_ID, 1, new RoutePolicyCandidate(RAW_JSON));
        var later = RoutePolicySourceEvent.available(SOURCE_ID, Long.MAX_VALUE, new RoutePolicyCandidate(RAW_JSON));

        assertThat(new SourceEventIdempotencyKeyFactory().create(first))
                .isEqualTo(new SourceEventIdempotencyKeyFactory().create(later));
    }

    @Test
    void changesForSourceIdRawWhitespaceOrAnyRawUtf8Byte() {
        var factory = new SourceEventIdempotencyKeyFactory();
        var baseline = factory.create(RoutePolicySourceEvent.available(
                SOURCE_ID, 1, new RoutePolicyCandidate(RAW_JSON)));

        assertThat(factory.create(RoutePolicySourceEvent.available(
                        "local-static-disaster-recovery", 1, new RoutePolicyCandidate(RAW_JSON))))
                .isNotEqualTo(baseline);
        assertThat(factory.create(RoutePolicySourceEvent.available(
                        SOURCE_ID, 1, new RoutePolicyCandidate(RAW_JSON + " "))))
                .isNotEqualTo(baseline);
        assertThat(factory.create(RoutePolicySourceEvent.available(
                        SOURCE_ID, 1, new RoutePolicyCandidate(RAW_JSON.replace("路线", "路線")))))
                .isNotEqualTo(baseline);
    }

    @Test
    void doesNotCreateAKeyForEventsWithoutCandidate() {
        var factory = new SourceEventIdempotencyKeyFactory();

        for (var status : new RoutePolicySourceEventStatus[] {
                RoutePolicySourceEventStatus.EMPTY,
                RoutePolicySourceEventStatus.REJECTED,
                RoutePolicySourceEventStatus.UNAVAILABLE
        }) {
            assertThat(factory.create(RoutePolicySourceEvent.withoutCandidate(SOURCE_ID, 1, status)))
                    .isEmpty();
        }
    }
}
