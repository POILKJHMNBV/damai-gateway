package com.damai.gateway.application.service.routing;

import com.damai.gateway.application.port.in.routing.PolicyViolation;
import com.damai.gateway.application.port.in.routing.RoutePolicyCandidate;
import com.damai.gateway.application.port.in.routing.ValidateRoutePolicyCommand;
import com.damai.gateway.application.port.in.routing.ValidationResult;

import com.damai.gateway.domain.routing.RoutePolicyBundle;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.NullNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.databind.node.TextNode;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.Comparator;
import java.util.List;
import java.lang.reflect.Modifier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** T023 的 raw JSON 映射、完整语义汇总和可信产物测试。 */
class RoutePolicyValidationServiceTest {

    private final RoutePolicyValidationService service = new RoutePolicyValidationService();

    /** 合法 raw JSON 必须映射全部 *Millis，并保留精确原文签发可信文档。 */
    @Test
    void shouldMapValidRawJsonToImmutableDomainBundle() {
        ObjectNode document = RoutePolicyTestDocuments.validWithChecksum();
        String raw = RoutePolicyTestDocuments.raw(document);
        ValidateRoutePolicyCommand command = new ValidateRoutePolicyCommand(new RoutePolicyCandidate(raw));

        ValidationResult result = service.validate(command);
        ValidatedRoutePolicyDocument validated = service.validateForActivation(command);
        RoutePolicyBundle bundle = validated.bundle();

        assertThat(result.valid()).isTrue();
        assertThat(result.version()).contains("1.2.3");
        assertThat(result.checksum()).contains(document.path("checksum").asText());
        assertThat(validated.rawJson()).isEqualTo(raw);
        assertThat(bundle.defaults().connectTimeout()).isEqualTo(Duration.ofMillis(2_000));
        assertThat(bundle.defaults().responseTimeout()).isEqualTo(Duration.ofMillis(10_000));
        assertThat(bundle.trafficPolicies().get("orders-limit").quotas().get(0).window())
                .isEqualTo(Duration.ofMillis(60_000));
        assertThat(bundle.canaryPolicies().get("orders-canary").canaryTarget().versionLabel())
                .isEqualTo("canary");
    }

    /** 可判定的 schema 与语义违规必须全部返回，并按 path/code/message 稳定排序。 */
    @Test
    void shouldCollectAllViolationsInStableOrder() {
        ObjectNode document = RoutePolicyTestDocuments.validWithChecksum();
        ObjectNode firstRoute = (ObjectNode) document.path("routes").get(0);
        firstRoute.put("uri", "https://user@example.com/orders?debug=true");
        firstRoute.put("canaryPolicyRef", "missing-canary");
        ((ArrayNode) firstRoute.path("methods")).add("TRACE");
        ((ObjectNode) firstRoute.path("protocolPolicy"))
                .put("streaming", true)
                .put("responseCacheEnabled", true);
        ((ObjectNode) document.path("trafficPolicies").path("orders-limit"))
                .put("policyId", "wrong-traffic-id");
        ((ObjectNode) document.path("canaryPolicies").path("orders-canary"))
                .put("policyId", "wrong-canary-id");
        ((ObjectNode) document.path("securityPolicies").path("secured"))
                .put("requestEncryptionMode", "LEGACY_V1");
        ObjectNode duplicate = firstRoute.deepCopy();
        duplicate.put("uri", "lb://another-service");
        ((ArrayNode) document.path("routes")).add(duplicate);
        ((ObjectNode) document.path("defaults")).put("discoveryLocatorEnabled", true);

        ValidationResult result = service.validate(new ValidateRoutePolicyCommand(
                new RoutePolicyCandidate(RoutePolicyTestDocuments.raw(document))));

        Comparator<PolicyViolation> order = Comparator.comparing(PolicyViolation::path)
                .thenComparing(PolicyViolation::code)
                .thenComparing(PolicyViolation::message);
        assertThat(result.valid()).isFalse();
        assertThat(result.violations()).isSortedAccordingTo(order);
        assertThat(result.violations()).extracting(PolicyViolation::code)
                .contains(
                        "CHECKSUM_MISMATCH",
                        "DISCOVERY_LOCATOR_ENABLED",
                        "DUPLICATE_ROUTE_ID",
                        "METHOD_NOT_ALLOWED",
                        "MISSING_REFERENCE",
                        "PATH_CONFLICT",
                        "POLICY_KEY_MISMATCH",
                        "SCHEMA_CONST",
                        "SCHEMA_ENUM",
                        "STREAMING_CACHE_CONFLICT",
                        "STREAMING_CRYPTO_CONFLICT",
                        "UNSAFE_URI");
    }

    /** 非法结果不得签发携带 domain 的可信文档。 */
    @Test
    void shouldRejectActivationWhenSemanticValidationFails() {
        ObjectNode document = RoutePolicyTestDocuments.validWithChecksum();
        ((ObjectNode) document.path("trafficPolicies").path("orders-limit"))
                .put("policyId", "different-id");
        ValidateRoutePolicyCommand command = new ValidateRoutePolicyCommand(
                new RoutePolicyCandidate(RoutePolicyTestDocuments.raw(document)));

        assertThatThrownBy(() -> service.validateForActivation(command))
                .isInstanceOf(RoutePolicyValidationException.class)
                .satisfies(exception -> assertThat(((RoutePolicyValidationException) exception)
                        .result().violations()).extracting(PolicyViolation::code)
                        .contains("POLICY_KEY_MISMATCH"));
    }

    /** 合法根文档后出现第二个 JSON 值时必须拒绝，且错误结果不得带出后续 raw JSON。 */
    @Test
    void shouldRejectTrailingJsonToken() {
        String trailingSecret = "{\"rawSecret\":\"do-not-leak\"}";
        String raw = RoutePolicyTestDocuments.raw(RoutePolicyTestDocuments.validWithChecksum())
                + "\n" + trailingSecret;

        ValidationResult result = service.validate(new ValidateRoutePolicyCommand(new RoutePolicyCandidate(raw)));

        assertThat(result.violations()).containsExactly(
                new PolicyViolation("TRAILING_JSON_TOKEN", "$", "candidate must contain exactly one JSON value"));
        assertThat(result.toString()).doesNotContain(trailingSecret, "do-not-leak");
    }

    /** 宽松 mapper 只能作为包内测试输入，服务仍必须固定拒绝所有非标准 JSON 语法。 */
    @Test
    void shouldKeepMapperInjectionNonPublicAndForceStrictJsonSyntax() throws NoSuchMethodException {
        var injectionConstructor = RoutePolicyValidationService.class.getDeclaredConstructor(ObjectMapper.class);
        assertThat(Modifier.isPublic(injectionConstructor.getModifiers())).isFalse();

        ObjectMapper permissiveMapper = new ObjectMapper()
                .enable(
                        JsonParser.Feature.ALLOW_COMMENTS,
                        JsonParser.Feature.ALLOW_YAML_COMMENTS,
                        JsonParser.Feature.ALLOW_UNQUOTED_FIELD_NAMES,
                        JsonParser.Feature.ALLOW_SINGLE_QUOTES,
                        JsonParser.Feature.ALLOW_NUMERIC_LEADING_ZEROS,
                        JsonParser.Feature.ALLOW_LEADING_PLUS_SIGN_FOR_NUMBERS,
                        JsonParser.Feature.ALLOW_LEADING_DECIMAL_POINT_FOR_NUMBERS,
                        JsonParser.Feature.ALLOW_TRAILING_DECIMAL_POINT_FOR_NUMBERS,
                        JsonParser.Feature.ALLOW_NON_NUMERIC_NUMBERS,
                        JsonParser.Feature.ALLOW_MISSING_VALUES,
                        JsonParser.Feature.ALLOW_TRAILING_COMMA)
                .disable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION);
        RoutePolicyValidationService strictService = new RoutePolicyValidationService(permissiveMapper);

        for (String syntax : List.of(
                "{\"value\":1,\"value\":2}",
                "{\"value\":1} // comment",
                "{'value':1}",
                "{value:1}",
                "{\"value\":NaN}",
                "{\"value\":01}",
                "{\"value\":+1}",
                "{\"value\":.1}",
                "{\"value\":1.}",
                "{\"value\":[1,,2]}",
                "{\"value\":1,}")) {
            ValidationResult result = strictService.validate(new ValidateRoutePolicyCommand(
                    new RoutePolicyCandidate(syntax)));
            assertThat(result.violations()).containsExactly(
                    new PolicyViolation("MALFORMED_JSON", "$", "candidate is not valid JSON"));
        }
    }

    /** routes 为 object 时只返回 schema 违规，不在跨字段语义遍历中触发空引用。 */
    @Test
    void shouldReportRoutesObjectAsSchemaViolationWithoutLeakingRawJson() {
        ObjectNode document = RoutePolicyTestDocuments.validWithChecksum();
        document.set("routes", RoutePolicyTestDocuments.MAPPER.createObjectNode().put("rawSecret", "do-not-leak"));

        ValidationResult result = service.validate(new ValidateRoutePolicyCommand(
                new RoutePolicyCandidate(RoutePolicyTestDocuments.raw(document))));

        assertThat(result.valid()).isFalse();
        assertThat(result.violations()).extracting(PolicyViolation::code).contains("SCHEMA_TYPE");
        assertThat(result.toString()).doesNotContain("rawSecret", "do-not-leak");
    }

    /** 根值、错误容器和错误元素类型均只能产生稳定排序的安全违规项。 */
    @Test
    void shouldSafelyCollectViolationsForWrongContainersAndElements() {
        ObjectNode routesObject = RoutePolicyTestDocuments.validWithChecksum();
        routesObject.set("routes", RoutePolicyTestDocuments.MAPPER.createObjectNode().put("rawSecret", "do-not-leak"));

        ObjectNode routeElement = RoutePolicyTestDocuments.validWithChecksum();
        ((ArrayNode) routeElement.path("routes")).set(0, TextNode.valueOf("raw-route-element"));

        ObjectNode methodsObject = RoutePolicyTestDocuments.validWithChecksum();
        ((ObjectNode) methodsObject.path("routes").get(0)).set("methods", RoutePolicyTestDocuments.MAPPER.createObjectNode());

        ObjectNode securityContainer = RoutePolicyTestDocuments.validWithChecksum();
        securityContainer.set("securityPolicies", RoutePolicyTestDocuments.MAPPER.createArrayNode());

        ObjectNode policyElements = RoutePolicyTestDocuments.validWithChecksum();
        ObjectNode trafficPolicies = (ObjectNode) policyElements.path("trafficPolicies");
        trafficPolicies.set("orders-limit", RoutePolicyTestDocuments.MAPPER.createArrayNode());
        ((ObjectNode) policyElements.path("canaryPolicies")).set("orders-canary", NullNode.instance);
        ((ObjectNode) policyElements.path("resiliencePolicies")).set("orders-default", TextNode.valueOf("raw-policy-element"));

        Comparator<PolicyViolation> order = Comparator.comparing(PolicyViolation::path)
                .thenComparing(PolicyViolation::code)
                .thenComparing(PolicyViolation::message);
        List<String> rawCandidates = List.of(
                "null", "[]", "\"scalar\"", "42",
                RoutePolicyTestDocuments.raw(routesObject),
                RoutePolicyTestDocuments.raw(routeElement),
                RoutePolicyTestDocuments.raw(methodsObject),
                RoutePolicyTestDocuments.raw(securityContainer),
                RoutePolicyTestDocuments.raw(policyElements));

        for (String raw : rawCandidates) {
            ValidationResult result = service.validate(new ValidateRoutePolicyCommand(new RoutePolicyCandidate(raw)));
            assertThat(result.valid()).isFalse();
            assertThat(result.violations()).isNotEmpty().isSortedAccordingTo(order);
            assertThat(result.toString()).doesNotContain(
                    "rawSecret", "do-not-leak", "raw-route-element", "raw-policy-element");
        }
    }

    /** malformed JSON 不得泄漏原文，且 version/checksum 摘要均为空。 */
    @Test
    void shouldReturnSafeMalformedJsonResult() {
        ValidationResult result = service.validate(new ValidateRoutePolicyCommand(
                new RoutePolicyCandidate("{\"version\":\"secret\",")));

        assertThat(result.valid()).isFalse();
        assertThat(result.version()).isEmpty();
        assertThat(result.checksum()).isEmpty();
        assertThat(result.violations()).containsExactly(
                new PolicyViolation("MALFORMED_JSON", "$", "candidate is not valid JSON"));
        assertThat(result.toString()).doesNotContain("secret");
    }
}
