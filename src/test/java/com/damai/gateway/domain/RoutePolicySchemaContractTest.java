package com.damai.gateway.domain;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 外部路由 schema 的轻量契约测试；只验证关键边界，不在 Phase 2 提前实现 schema adapter。
 */
class RoutePolicySchemaContractTest {

    private static final Path SCHEMA = Path.of(
            "specs/001-production-grade-gateway/contracts/route-policy.schema.json");

    @Test
    void schemaUsesStrictSemVerAndLowercaseChecksumVectors() throws Exception {
        JsonNode schema = new ObjectMapper().readTree(Files.readString(SCHEMA));
        Pattern version = Pattern.compile(schema.at("/properties/version/pattern").asText());
        Pattern checksum = Pattern.compile(schema.at("/properties/checksum/pattern").asText());

        for (String legal : new String[] {"0.0.0", "1.2.3-alpha.1", "1.2.3+build.7"}) {
            assertTrue(version.matcher(legal).matches(), legal);
        }
        for (String illegal : new String[] {"1.0.0-01", "1.0.0-alpha.01", "01.0.0", "1.0.0-"}) {
            assertFalse(version.matcher(illegal).matches(), illegal);
        }
        assertTrue(checksum.matcher("a".repeat(64)).matches());
        assertFalse(checksum.matcher("A".repeat(64)).matches());
        assertFalse(checksum.matcher("a".repeat(63)).matches());
        assertFalse(checksum.matcher("a".repeat(65)).matches());

        JsonNode routeMethods = schema.at("/$defs/route/properties/methods/items/enum");
        assertFalse(routeMethods.toString().contains("CONNECT"));
        assertFalse(routeMethods.toString().contains("TRACE"));
        assertFalse(schema.at("/$defs/releaseTarget/required").toString().contains("versionLabel"));
        assertEquals("uri", schema.at("/$defs/route/properties/uri/format").asText());
        assertEquals(DomainLimits.MAX_ROUTES, schema.at("/properties/routes/maxItems").asInt());
        assertEquals(DomainLimits.MAX_POLICIES_PER_TYPE,
                schema.at("/properties/securityPolicies/maxProperties").asInt());
        assertEquals(DomainLimits.MAX_PATHS_PER_ROUTE,
                schema.at("/$defs/route/properties/paths/maxItems").asInt());
        assertEquals(DomainLimits.MAX_SMALL_COLLECTION_ENTRIES,
                schema.at("/$defs/securityPolicy/properties/requiredScopes/maxItems").asInt());
        assertEquals(DomainLimits.MAX_QUOTA_WINDOWS,
                schema.at("/$defs/trafficPolicy/properties/quotas/maxItems").asInt());
        assertEquals(DomainLimits.MAX_CANARY_WHITELIST_ENTRIES,
                schema.at("/$defs/canaryPolicy/properties/whitelistSubjects/maxItems").asInt());
        assertEquals(DomainLimits.MAX_METADATA_SELECTORS,
                schema.at("/$defs/releaseTarget/properties/metadataSelector/maxProperties").asInt());
        assertEquals(DomainLimits.MAX_REQUEST_BYTES,
                schema.at("/$defs/protocolPolicy/properties/maxRequestBytes/maximum").asInt());
        assertEquals(DomainLimits.MAX_RESPONSE_TRANSFORM_BYTES,
                schema.at("/$defs/protocolPolicy/properties/maxResponseTransformBytes/maximum").asInt());
        assertEquals(DomainLimits.MAX_CONNECT_TIMEOUT.toMillis(),
                schema.at("/$defs/resiliencePolicy/properties/connectTimeoutMillis/maximum").asLong());
        assertEquals(DomainLimits.MAX_RESPONSE_TIMEOUT.toMillis(),
                schema.at("/$defs/resiliencePolicy/properties/responseTimeoutMillis/maximum").asLong());
        assertEquals(DomainLimits.MAX_RETRY_ATTEMPTS,
                schema.at("/$defs/resiliencePolicy/properties/retry/properties/maxAttempts/maximum").asInt());
        assertEquals(DomainLimits.MAX_RETRY_BACKOFF.toMillis(),
                schema.at("/$defs/resiliencePolicy/properties/retry/properties/backoffMillis/maximum").asLong());
        assertEquals(DomainLimits.MAX_RETRY_TOTAL_BUDGET.toMillis(),
                schema.at("/$defs/resiliencePolicy/properties/retry/properties/totalBudgetMillis/maximum").asLong());
        assertEquals(DomainLimits.MAX_CIRCUIT_SLIDING_WINDOW,
                schema.at("/$defs/resiliencePolicy/properties/circuitBreaker/properties/slidingWindow/maximum")
                        .asInt());
        assertEquals(DomainLimits.MAX_TOKEN_REPLENISH_RATE,
                schema.at("/$defs/trafficPolicy/properties/tokenBucket/properties/replenishRate/maximum")
                        .asDouble());
        assertEquals(DomainLimits.MAX_TOKEN_OR_QUOTA,
                schema.at("/$defs/trafficPolicy/properties/tokenBucket/properties/burstCapacity/maximum").asLong());
        assertEquals(DomainLimits.MAX_QUOTA_WINDOW.toMillis(),
                schema.at("/$defs/trafficPolicy/properties/quotas/items/properties/windowMillis/maximum").asLong());
        assertEquals(DomainLimits.MAX_LOCAL_CONCURRENT,
                schema.at("/$defs/trafficPolicy/properties/localConcurrency/properties/maxConcurrent/maximum")
                        .asInt());
        assertEquals(DomainLimits.MAX_LOCAL_WAIT.toMillis(),
                schema.at("/$defs/trafficPolicy/properties/localConcurrency/properties/maxWaitMillis/maximum")
                        .asLong());
        assertEquals(DomainLimits.MAX_LOCAL_QUEUE,
                schema.at("/$defs/trafficPolicy/properties/localConcurrency/properties/maxQueue/maximum").asInt());
    }
}
