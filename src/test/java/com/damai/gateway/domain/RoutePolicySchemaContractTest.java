package com.damai.gateway.domain;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Pattern;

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
    }
}
