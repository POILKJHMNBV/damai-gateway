package com.damai.gateway.application.service.routing;

import com.damai.gateway.application.port.in.routing.PolicyViolation;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.networknt.schema.JsonSchema;
import com.networknt.schema.JsonSchemaFactory;
import com.networknt.schema.SchemaValidatorsConfig;
import com.networknt.schema.SpecVersion;
import com.networknt.schema.ValidationMessage;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * 基于 classpath route-policy contract 的 Draft 2020-12 校验器。
 *
 * <p>校验器只接收 {@link JsonNode}，不会在 schema 阶段构造任何领域对象。底层校验器
 * 关闭 fail-fast 与 default 注入；本边界另外显式执行 contract 使用的 date-time/URI
 * format assertion，避免 Draft 2020-12 将 format 仅作为 annotation 的默认行为。</p>
 */
final class Draft202012SchemaValidator {

    /** route-policy 唯一运行时 schema 的 classpath 路径。 */
    static final String SCHEMA_RESOURCE = "/contracts/route-policy.schema.json";

    /** format assertion 必须显式开启，不能依赖底层库或 meta-schema 的默认值。 */
    private static final boolean FORMAT_ASSERTION_ENABLED = true;

    /** 已按 Draft 2020-12 编译的只读 schema，单次校验不会修改候选树。 */
    private final JsonSchema schema;

    /** 使用应用统一的 Jackson 语法树模型加载 Draft 2020-12 schema。 */
    Draft202012SchemaValidator() {
        this(new ObjectMapper());
    }

    /**
     * 加载 schema 并固定非短路、只读且不注入默认值的校验设置。
     *
     * @param mapper 只用于解析 schema 资源的 mapper
     */
    Draft202012SchemaValidator(ObjectMapper mapper) {
        Objects.requireNonNull(mapper, "mapper must not be null");
        JsonNode schemaNode;
        try (InputStream input = Draft202012SchemaValidator.class.getResourceAsStream(SCHEMA_RESOURCE)) {
            if (input == null) {
                throw new IllegalStateException("route-policy schema resource is missing");
            }
            schemaNode = mapper.readTree(input);
        } catch (IOException exception) {
            throw new IllegalStateException("route-policy schema cannot be loaded", exception);
        }
        if (!"https://json-schema.org/draft/2020-12/schema".equals(schemaNode.path("$schema").asText())) {
            throw new IllegalStateException("route-policy schema must declare Draft 2020-12");
        }
        SchemaValidatorsConfig config = new SchemaValidatorsConfig();
        config.setFailFast(false);
        config.setTypeLoose(false);
        config.setApplyDefaultsStrategy(new com.networknt.schema.ApplyDefaultsStrategy(false, false, false));
        this.schema = JsonSchemaFactory.getInstance(SpecVersion.VersionFlag.V202012)
                .getSchema(schemaNode, config);
    }

    /**
     * 返回全部 schema 与 format 违规，诊断只保留路径、稳定代码和固定消息。
     *
     * @param instance 待校验的 JSON 树
     * @return 未排序的安全违规列表，统一结果边界负责稳定排序
     */
    List<PolicyViolation> validate(JsonNode instance) {
        Objects.requireNonNull(instance, "instance must not be null");
        List<PolicyViolation> violations = new ArrayList<>();
        for (ValidationMessage message : schema.validate(instance)) {
            String keyword = message.getType() == null ? "unknown" : message.getType();
            violations.add(new PolicyViolation(
                    "SCHEMA_" + keyword.toUpperCase(Locale.ROOT).replace('-', '_'),
                    normalizePath(message.getPath()),
                    "value violates JSON Schema keyword " + keyword));
        }
        if (FORMAT_ASSERTION_ENABLED) {
            assertContractFormats(instance, violations);
        }
        return List.copyOf(violations);
    }

    /** 返回显式 format assertion 开关，供测试证明配置没有退化为 annotation。 */
    boolean formatAssertionEnabled() {
        return FORMAT_ASSERTION_ENABLED;
    }

    /** 对 contract 声明的两个 format 执行 assertion，并避免与底层校验结果重复。 */
    private static void assertContractFormats(JsonNode root, List<PolicyViolation> violations) {
        JsonNode issuedAt = root.get("issuedAt");
        if (issuedAt != null && issuedAt.isTextual()) {
            try {
                OffsetDateTime.parse(issuedAt.textValue());
            } catch (DateTimeParseException exception) {
                addFormatViolation(violations, "$.issuedAt", "value is not a valid RFC 3339 date-time");
            }
        }
        JsonNode routes = root.get("routes");
        if (routes != null && routes.isArray()) {
            for (int index = 0; index < routes.size(); index++) {
                JsonNode uriNode = routes.get(index).get("uri");
                if (uriNode != null && uriNode.isTextual() && !isAbsoluteUri(uriNode.textValue())) {
                    addFormatViolation(violations, "$.routes[" + index + "].uri", "value is not an absolute URI");
                }
            }
        }
    }

    /** 解析绝对 URI；安全 scheme、host、userinfo/query/fragment 属于 T023 语义层。 */
    private static boolean isAbsoluteUri(String value) {
        try {
            URI uri = URI.create(value);
            return uri.isAbsolute();
        } catch (IllegalArgumentException exception) {
            return false;
        }
    }

    /** 添加 format 违规时按 path 去重，兼容底层版本可能已经执行 assertion 的情况。 */
    private static void addFormatViolation(List<PolicyViolation> violations, String path, String message) {
        boolean exists = violations.stream()
                .anyMatch(violation -> violation.path().equals(path) && violation.code().equals("SCHEMA_FORMAT"));
        if (!exists) {
            violations.add(new PolicyViolation("SCHEMA_FORMAT", path, message));
        }
    }

    /** networknt 1.x 已输出 JSONPath；空路径统一规范为根，避免库版本差异泄漏到契约。 */
    private static String normalizePath(String path) {
        return path == null || path.isBlank() ? "$" : path;
    }
}
