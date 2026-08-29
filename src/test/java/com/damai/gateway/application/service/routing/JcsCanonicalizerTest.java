package com.damai.gateway.application.service.routing;

import com.damai.gateway.application.port.in.routing.PolicyViolation;
import com.damai.gateway.application.port.in.routing.RoutePolicyCandidate;
import com.damai.gateway.application.port.in.routing.ValidateRoutePolicyCommand;
import com.damai.gateway.application.port.in.routing.ValidationResult;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** T024 的 RFC 8785 金样、数组顺序、checksum 格式和篡改测试。 */
class JcsCanonicalizerTest {

    /** RFC 8785 示例必须使用 ECMAScript 数值文本、UTF-16 键排序和最小字符串转义。 */
    @Test
    void shouldMatchRfc8785CanonicalGoldenVector() throws Exception {
        String input = """
                {
                  "numbers": [333333333.33333329, 1E30, 4.50, 2e-3, 0.000000000000000000000000001],
                  "string": "€$\\u000f\\nA'B\\\"\\\\\\\"/",
                  "literals": [null, true, false]
                }
                """;
        JsonNode node = RoutePolicyTestDocuments.MAPPER.readTree(input);

        assertThat(JcsCanonicalizer.canonicalize(node)).isEqualTo(
                "{\"literals\":[null,true,false],\"numbers\":[333333333.3333333,1e+30,4.5,0.002,1e-27],"
                        + "\"string\":\"€$\\u000f\\nA'B\\\"\\\\\\\"/\"}");
    }

    /** binary64 最小正数必须按 ECMAScript 输出 5e-324，而不是 Java 17 的 4.9E-324。 */
    @Test
    void shouldCanonicalizeExtremeIeee754Number() throws Exception {
        JsonNode node = RoutePolicyTestDocuments.MAPPER.readTree("5e-324");

        assertThat(JcsCanonicalizer.canonicalize(node)).isEqualTo("5e-324");
    }

    /** 只排除顶层 checksum，保留数组顺序且不注入任何缺省属性。 */
    @Test
    void shouldExcludeOnlyTopLevelChecksumAndPreserveArrayOrder() throws Exception {
        ObjectNode document = (ObjectNode) RoutePolicyTestDocuments.MAPPER.readTree(
                "{\"z\":1,\"checksum\":\"ignored\",\"a\":[3,2,1],\"nested\":{\"checksum\":\"kept\"}}");

        assertThat(JcsCanonicalizer.canonicalizeWithoutChecksum(document))
                .isEqualTo("{\"a\":[3,2,1],\"nested\":{\"checksum\":\"kept\"},\"z\":1}");
        assertThat(document.has("checksum")).isTrue();
        assertThat(document.has("defaults")).isFalse();
    }

    /** checksum 使用固定 UTF-8 金样；篡改值或数组顺序后必须失配。 */
    @Test
    void shouldMatchGoldenChecksumAndDetectTampering() throws Exception {
        ObjectNode document = (ObjectNode) RoutePolicyTestDocuments.MAPPER.readTree(
                "{\"z\":1,\"a\":[3,2,1]}");
        String checksum = JcsCanonicalizer.sha256WithoutChecksum(document);
        document.put("checksum", checksum);

        assertThat(checksum)
                .isEqualTo("317f7ae9e3098f1b542ecc1a158a50d46d4e5c2fb63753274e0f9c2a4a221f90");
        assertThat(JcsCanonicalizer.checksumMatches(document, checksum)).isTrue();
        assertThat(JcsCanonicalizer.checksumMatches(document, checksum.toUpperCase())).isFalse();

        ArrayNode values = (ArrayNode) document.path("a");
        values.removeAll().add(1).add(2).add(3);
        assertThat(JcsCanonicalizer.checksumMatches(document, checksum)).isFalse();
    }

    /** 完整校验管线必须把内容篡改报告为稳定 checksum 违规。 */
    @Test
    void shouldRejectTamperedRoutePolicyDocument() {
        ObjectNode document = RoutePolicyTestDocuments.validWithChecksum();
        ((ObjectNode) document.path("routes").get(0)).put("order", 11);

        ValidationResult result = new RoutePolicyValidationService().validate(
                new ValidateRoutePolicyCommand(new RoutePolicyCandidate(RoutePolicyTestDocuments.raw(document))));

        assertThat(result.violations()).contains(
                new PolicyViolation("CHECKSUM_MISMATCH", "$.checksum", "checksum does not match canonical JSON"));
    }
}
