package com.damai.gateway.application.service.routing;

import com.damai.gateway.application.port.in.routing.PolicyViolation;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** T022 的 schema 资源、Draft、format assertion 与边界向量测试。 */
class Draft202012SchemaValidatorTest {

    private final Draft202012SchemaValidator validator = new Draft202012SchemaValidator();

    /** resources 中的 schema 必须与唯一外部 contract 逐字节一致。 */
    @Test
    void shouldPackageTheAuthoritativeDraft202012SchemaResource() throws IOException {
        String contract = Files.readString(Path.of(
                "specs/001-production-grade-gateway/contracts/route-policy.schema.json"));
        String resource;
        try (var input = getClass().getResourceAsStream(Draft202012SchemaValidator.SCHEMA_RESOURCE)) {
            assertThat(input).isNotNull();
            resource = new String(input.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
        }

        JsonNode schema = RoutePolicyTestDocuments.MAPPER.readTree(resource);
        assertThat(normalizeText(resource)).isEqualTo(normalizeText(contract));
        assertThat(schema.path("$schema").asText())
                .isEqualTo("https://json-schema.org/draft/2020-12/schema");
        assertThat(validator.formatAssertionEnabled()).isTrue();
    }

    /** schema 合法输入保持为 JsonNode；policy key 语义错误不会在本阶段构造 domain。 */
    @Test
    void shouldValidateOnlySchemaWithoutConstructingDomain() {
        ObjectNode document = RoutePolicyTestDocuments.validWithoutChecksum();
        ((ObjectNode) document.path("trafficPolicies").path("orders-limit"))
                .put("policyId", "different-id");

        assertThat(validator.validate(document)).isEmpty();
    }

    /** 严格版本、摘要、方法白名单、date-time 与 URI format 必须一次返回全部错误。 */
    @Test
    void shouldRejectInvalidContractAndFormatVectorsWithoutFailFast() {
        ObjectNode document = RoutePolicyTestDocuments.validWithoutChecksum();
        document.put("version", "01.2.3");
        document.put("issuedAt", "2026-99-99 00:00:00");
        document.put("checksum", "A".repeat(64));
        ObjectNode route = (ObjectNode) document.path("routes").get(0);
        route.put("uri", "not an absolute uri");
        ((ArrayNode) route.path("methods")).add("TRACE");

        List<PolicyViolation> violations = validator.validate(document);

        assertThat(violations).extracting(PolicyViolation::path)
                .contains("$.version", "$.issuedAt", "$.checksum", "$.routes[0].uri", "$.routes[0].methods[2]");
        assertThat(violations).extracting(PolicyViolation::code).contains("SCHEMA_FORMAT");
        assertThat(violations.size()).isGreaterThanOrEqualTo(5);
    }

    /** 硬上限边界值可通过，超过一字节必须被 schema 拒绝。 */
    @Test
    void shouldEnforceBodyLimitBoundary() {
        ObjectNode document = RoutePolicyTestDocuments.validWithoutChecksum();
        ObjectNode protocol = (ObjectNode) document.path("routes").get(0).path("protocolPolicy");
        protocol.put("maxRequestBytes", 1_073_741_824);
        assertThat(validator.validate(document)).isEmpty();

        protocol.put("maxRequestBytes", 1_073_741_825L);
        assertThat(validator.validate(document))
                .extracting(PolicyViolation::path)
                .contains("$.routes[0].protocolPolicy.maxRequestBytes");
    }

    /** 复制契约只忽略平台换行与末尾换行，不允许 JSON 内容发生漂移。 */
    private static String normalizeText(String value) {
        return value.replace("\r\n", "\n").stripTrailing();
    }
}
