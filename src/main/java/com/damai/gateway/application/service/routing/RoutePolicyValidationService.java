package com.damai.gateway.application.service.routing;

import com.damai.gateway.application.port.in.routing.PolicyViolation;
import com.damai.gateway.application.port.in.routing.RoutePolicyCandidate;
import com.damai.gateway.application.port.in.routing.RoutePolicyValidationUseCase;
import com.damai.gateway.application.port.in.routing.ValidateRoutePolicyCommand;
import com.damai.gateway.application.port.in.routing.ValidationResult;
import com.damai.gateway.domain.DomainValidation;
import com.damai.gateway.domain.access.AuthenticationMode;
import com.damai.gateway.domain.access.EncryptionMode;
import com.damai.gateway.domain.access.SecurityFailureMode;
import com.damai.gateway.domain.access.SecurityPolicy;
import com.damai.gateway.domain.access.SignatureMode;
import com.damai.gateway.domain.release.CanaryHashKey;
import com.damai.gateway.domain.release.CanaryPolicy;
import com.damai.gateway.domain.release.MissingIdentityAction;
import com.damai.gateway.domain.release.ReleaseTarget;
import com.damai.gateway.domain.routing.CircuitBreakerPolicy;
import com.damai.gateway.domain.routing.FallbackMode;
import com.damai.gateway.domain.routing.GatewayDefaults;
import com.damai.gateway.domain.routing.GatewayRoutePolicy;
import com.damai.gateway.domain.routing.HttpMethod;
import com.damai.gateway.domain.routing.LegacyCompatibility;
import com.damai.gateway.domain.routing.ProtocolPolicy;
import com.damai.gateway.domain.routing.ResiliencePolicy;
import com.damai.gateway.domain.routing.RetryPolicy;
import com.damai.gateway.domain.routing.RoutePolicyBundle;
import com.damai.gateway.domain.traffic.BackendFailureMode;
import com.damai.gateway.domain.traffic.LocalConcurrencyPolicy;
import com.damai.gateway.domain.traffic.MissingKeyAction;
import com.damai.gateway.domain.traffic.QuotaWindow;
import com.damai.gateway.domain.traffic.TokenBucket;
import com.damai.gateway.domain.traffic.TrafficDimension;
import com.damai.gateway.domain.traffic.TrafficPolicy;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.net.URI;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * RoutePolicyBundle 的完整入站校验用例。
 *
 * <p>处理顺序固定为“有界 raw JSON 解析 → Draft 2020-12 schema → 语义规则 →
 * JCS/checksum → domain 映射 → 可信文档签发”。schema 阶段只看到 JsonNode，任何
 * 格式错误都不能通过构造领域对象的副作用被掩盖。</p>
 */
public final class RoutePolicyValidationService implements RoutePolicyValidationUseCase {

    /** raw JSON 解析器，强制拒绝重复对象键以消除同名字段歧义。 */
    private final ObjectMapper mapper;

    /** 只操作 JSON 树的 Draft 2020-12 schema 边界。 */
    private final Draft202012SchemaValidator schemaValidator;

    /** 创建使用 route-policy classpath schema 的校验服务。 */
    public RoutePolicyValidationService() {
        this(new ObjectMapper());
    }

    /**
     * 创建校验服务；该构造器只在本包可见，避免外部调用方改变安全解析规则。
     *
     * @param mapper 测试使用的 mapper；宽松 parser flags 会在本边界被强制关闭
     */
    RoutePolicyValidationService(ObjectMapper mapper) {
        this.mapper = strictJsonMapper(mapper);
        this.schemaValidator = new Draft202012SchemaValidator(this.mapper);
    }

    /**
     * 固定为单一严格 JSON 语法配置，不能由注入的 mapper 放宽重复键或非标准语法。
     *
     * @param source 构造器调用方提供的 mapper
     * @return 已收紧 parser flags 的独立 mapper
     */
    private static ObjectMapper strictJsonMapper(ObjectMapper source) {
        Objects.requireNonNull(source, "mapper must not be null");
        return source.copy()
                .disable(
                        JsonParser.Feature.ALLOW_COMMENTS,
                        JsonParser.Feature.ALLOW_YAML_COMMENTS,
                        JsonParser.Feature.ALLOW_UNQUOTED_FIELD_NAMES,
                        JsonParser.Feature.ALLOW_SINGLE_QUOTES,
                        JsonParser.Feature.ALLOW_UNQUOTED_CONTROL_CHARS,
                        JsonParser.Feature.ALLOW_BACKSLASH_ESCAPING_ANY_CHARACTER,
                        JsonParser.Feature.ALLOW_NUMERIC_LEADING_ZEROS,
                        JsonParser.Feature.ALLOW_LEADING_PLUS_SIGN_FOR_NUMBERS,
                        JsonParser.Feature.ALLOW_LEADING_DECIMAL_POINT_FOR_NUMBERS,
                        JsonParser.Feature.ALLOW_TRAILING_DECIMAL_POINT_FOR_NUMBERS,
                        JsonParser.Feature.ALLOW_NON_NUMERIC_NUMBERS,
                        JsonParser.Feature.ALLOW_MISSING_VALUES,
                        JsonParser.Feature.ALLOW_TRAILING_COMMA)
                .enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION)
                .enable(DeserializationFeature.FAIL_ON_READING_DUP_TREE_KEY);
    }

    /**
     * 执行完整校验并只返回安全摘要；raw JSON 和 domain bundle 不进入结果对象。
     *
     * @param command 有界 raw JSON 命令
     * @return 全量、稳定排序的违规结果
     */
    @Override
    public ValidationResult validate(ValidateRoutePolicyCommand command) {
        return evaluate(command).result();
    }

    /**
     * 执行完整校验并签发 PUBLISH 唯一可接受的可信文档。
     *
     * @param command 有界 raw JSON 命令
     * @return 保留原文的可信文档
     * @throws RoutePolicyValidationException 任一校验阶段存在违规
     */
    ValidatedRoutePolicyDocument validateForActivation(ValidateRoutePolicyCommand command) {
        Evaluation evaluation = evaluate(command);
        if (!evaluation.result().valid()) {
            throw new RoutePolicyValidationException(evaluation.result());
        }
        return ValidatedRoutePolicyDocument.issueFromValidator(
                command.candidate(), evaluation.bundle(), evaluation.result().version().orElseThrow(),
                evaluation.result().checksum().orElseThrow());
    }

    /** 解析、校验、映射并汇总一次候选文档，不在首个错误处短路。 */
    private Evaluation evaluate(ValidateRoutePolicyCommand command) {
        RoutePolicyCandidate candidate = command.candidate();
        JsonNode root;
        try (JsonParser parser = mapper.createParser(candidate.json())) {
            root = mapper.readTree(parser);
            if (root != null) {
                // readTree 只消费一个根值；必须主动读取下一个 token，防止“合法文档 + 第二个值”被接受。
                JsonToken trailingToken = parser.nextToken();
                if (trailingToken != null) {
                    return new Evaluation(invalid(Optional.empty(), Optional.empty(), List.of(
                            violation("TRAILING_JSON_TOKEN", "$", "candidate must contain exactly one JSON value"))), null);
                }
            }
        } catch (IOException exception) {
            return new Evaluation(invalid(Optional.empty(), Optional.empty(), List.of(
                    violation("MALFORMED_JSON", "$", "candidate is not valid JSON"))), null);
        }
        if (root == null) {
            return new Evaluation(invalid(Optional.empty(), Optional.empty(), List.of(
                    violation("MALFORMED_JSON", "$", "candidate is empty JSON input"))), null);
        }

        Optional<String> version = readableVersion(root);
        Optional<String> checksum = readableChecksum(root);
        List<PolicyViolation> violations = new ArrayList<>();
        try {
            violations.addAll(schemaValidator.validate(root));
            // 语义层仍只操作 JsonNode，并使用类型护栏安全读取；因此 schema 失败时也能继续
            // 汇总可判定的跨字段违规，但只有全部规则通过后才允许构造领域对象。
            if (root.isObject()) {
                collectSemanticViolations(root, violations);
            }
            collectChecksumViolation(root, violations);
        } catch (RuntimeException exception) {
            // 坏容器不能把管理校验边界变成 500；固定文本也避免实现异常或 raw JSON 外泄。
            violations.add(violation("VALIDATION_BOUNDARY_ERROR", "$",
                    "candidate cannot be safely validated"));
        }

        RoutePolicyBundle bundle = null;
        if (violations.isEmpty()) {
            try {
                bundle = mapBundle(root);
            } catch (RuntimeException exception) {
                // 领域值对象是最后一道边界；此处只输出稳定分类，不把实现异常或配置值泄漏出去。
                violations.add(violation("DOMAIN_MAPPING", "$", "candidate cannot be mapped to the domain model"));
            }
        }
        ValidationResult result = violations.isEmpty()
                ? new ValidationResult(true, version, checksum, List.of())
                : invalid(version, checksum, violations);
        return new Evaluation(result, bundle);
    }

    /** 收集不依赖 domain 构造器的跨对象语义约束，确保同一候选一次报告全部违规。 */
    private static void collectSemanticViolations(JsonNode root, List<PolicyViolation> violations) {
        JsonNode defaults = root.path("defaults");
        if (defaults.path("discoveryLocatorEnabled").asBoolean(false)) {
            violations.add(violation("DISCOVERY_LOCATOR_ENABLED", "$.defaults.discoveryLocatorEnabled",
                    "discovery locator must remain disabled"));
        }

        collectPolicyKeyViolations(root.path("trafficPolicies"), "trafficPolicies", violations);
        collectPolicyKeyViolations(root.path("canaryPolicies"), "canaryPolicies", violations);

        JsonNode routes = root.get("routes");
        if (routes == null || !routes.isArray()) {
            // schema 已负责报告容器类型；这里不把错误容器当作数组继续遍历。
            collectRetryAndTrafficSemantics(root, violations);
            collectCanarySemantics(root, violations);
            return;
        }

        Set<String> routeIds = new LinkedHashSet<>();
        List<RoutePath> enabledPaths = new ArrayList<>();
        for (int index = 0; index < routes.size(); index++) {
            JsonNode route = routes.get(index);
            if (route == null || !route.isObject()) {
                // schema 已报告元素类型错误；跳过该元素，保证语义收集只处理对象。
                continue;
            }
            String path = "$.routes[" + index + "]";
            JsonNode routeId = route.get("routeId");
            if (routeId != null && routeId.isTextual() && !routeIds.add(routeId.textValue())) {
                violations.add(violation("DUPLICATE_ROUTE_ID", path + ".routeId", "routeId must be unique"));
            }
            collectReference(route, root, path, "securityPolicyRef", "securityPolicies", true, violations);
            collectReference(route, root, path, "resiliencePolicyRef", "resiliencePolicies", true, violations);
            collectReference(route, root, path, "trafficPolicyRef", "trafficPolicies", false, violations);
            collectReference(route, root, path, "canaryPolicyRef", "canaryPolicies", false, violations);
            collectRouteSemanticViolations(route, root, path, violations);
            JsonNode paths = route.get("paths");
            if (route.path("enabled").asBoolean(false) && paths != null && paths.isArray()) {
                List<RoutePath> currentPaths = new ArrayList<>();
                for (JsonNode routePath : paths) {
                    if (!routePath.isTextual()) {
                        continue;
                    }
                    String current = routePath.asText();
                    for (RoutePath previous : enabledPaths) {
                        if (pathsOverlap(previous.path(), current)
                                && methodsOverlap(previous.methods(), route.path("methods"))) {
                            violations.add(violation("PATH_CONFLICT", path + ".paths",
                                    "enabled route path patterns overlap"));
                        }
                    }
                    currentPaths.add(new RoutePath(current, route.path("methods")));
                }
                // 同一路由内的多个 path 共享完全相同的目标和策略，不构成路由间歧义。
                enabledPaths.addAll(currentPaths);
            }
        }

        collectRetryAndTrafficSemantics(root, violations);
        collectCanarySemantics(root, violations);
    }

    /** 校验 map key 与对象内部 policyId 一致，且不把不可信键放入领域映射。 */
    private static void collectPolicyKeyViolations(JsonNode policies, String field, List<PolicyViolation> violations) {
        if (!policies.isObject()) {
            return;
        }
        Iterator<Map.Entry<String, JsonNode>> entries = policies.fields();
        while (entries.hasNext()) {
            Map.Entry<String, JsonNode> entry = entries.next();
            if (entry.getValue().isObject()
                    && !entry.getKey().equals(entry.getValue().path("policyId").asText())) {
                violations.add(violation("POLICY_KEY_MISMATCH", "$." + field + "." + entry.getKey() + ".policyId",
                        "map key must equal policyId"));
            }
        }
    }

    /** 校验路由引用存在；可选引用缺失时不产生错误。 */
    private static void collectReference(
            JsonNode route, JsonNode root, String path, String field, String policyCollection,
            boolean required, List<PolicyViolation> violations) {
        JsonNode reference = route.get(field);
        if (reference == null) {
            if (required) {
                violations.add(violation("MISSING_REFERENCE", path + "." + field, "required policy reference is missing"));
            }
            return;
        }
        JsonNode policies = root.get(policyCollection);
        if (!reference.isTextual() || policies == null || !policies.isObject()) {
            return;
        }
        if (!policies.has(reference.textValue())) {
            violations.add(violation("MISSING_REFERENCE", path + "." + field, "referenced policy does not exist"));
        }
    }

    /** 校验 URI、方法以及流式、加密、缓存之间的安全组合。 */
    private static void collectRouteSemanticViolations(
            JsonNode route, JsonNode root, String path, List<PolicyViolation> violations) {
        JsonNode uriNode = route.get("uri");
        if (uriNode != null && uriNode.isTextual()) {
            try {
                URI uri = URI.create(uriNode.textValue());
                String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(java.util.Locale.ROOT);
                if (!(scheme.equals("lb") || scheme.equals("https")) || uri.getHost() == null
                        || uri.getHost().isBlank() || uri.getUserInfo() != null
                        || uri.getQuery() != null || uri.getFragment() != null) {
                    violations.add(violation("UNSAFE_URI", path + ".uri", "URI must be a host-only lb or https target"));
                }
            } catch (IllegalArgumentException exception) {
                violations.add(violation("UNSAFE_URI", path + ".uri", "URI is not a safe downstream target"));
            }
        }
        JsonNode methods = route.get("methods");
        if (methods != null && methods.isArray()) {
            for (int index = 0; index < methods.size(); index++) {
                JsonNode methodNode = methods.get(index);
                if (methodNode != null && methodNode.isTextual()
                        && (methodNode.textValue().equals("CONNECT") || methodNode.textValue().equals("TRACE"))) {
                    violations.add(violation("METHOD_NOT_ALLOWED", path + ".methods[" + index + "]",
                            "CONNECT and TRACE are not approved"));
                }
            }
        }
        JsonNode protocol = route.get("protocolPolicy");
        if (protocol == null || !protocol.isObject()) {
            return;
        }
        JsonNode securityPolicies = root.get("securityPolicies");
        JsonNode security = securityPolicies != null && securityPolicies.isObject()
                ? securityPolicies.get(route.path("securityPolicyRef").asText()) : null;
        boolean streaming = protocol.path("streaming").asBoolean(false);
        boolean websocket = protocol.path("websocket").asBoolean(false);
        boolean cache = protocol.path("responseCacheEnabled").asBoolean(false);
        boolean encrypted = security != null && security.isObject()
                && (!"NONE".equals(security.path("requestEncryptionMode").asText())
                        || !"NONE".equals(security.path("responseEncryptionMode").asText()));
        if (websocket && !streaming) {
            violations.add(violation("WEBSOCKET_REQUIRES_STREAMING", path + ".protocolPolicy.websocket",
                    "websocket routes must be streaming"));
        }
        if ((streaming || websocket) && encrypted) {
            violations.add(violation("STREAMING_CRYPTO_CONFLICT", path + ".protocolPolicy",
                    "streaming routes cannot enable body encryption"));
        }
        if ((streaming || websocket) && cache) {
            violations.add(violation("STREAMING_CACHE_CONFLICT", path + ".protocolPolicy.responseCacheEnabled",
                    "streaming routes cannot enable response cache"));
        }
    }

    /** 校验重试安全条件和令牌桶内部关系。 */
    private static void collectRetryAndTrafficSemantics(JsonNode root, List<PolicyViolation> violations) {
        JsonNode resiliencePolicies = root.get("resiliencePolicies");
        if (resiliencePolicies != null && resiliencePolicies.isObject()) {
            Iterator<Map.Entry<String, JsonNode>> resilience = resiliencePolicies.fields();
            while (resilience.hasNext()) {
                Map.Entry<String, JsonNode> entry = resilience.next();
                if (!entry.getValue().isObject()) {
                    continue;
                }
                JsonNode retry = entry.getValue().get("retry");
                if (retry == null || !retry.isObject()) {
                    continue;
                }
                boolean nonIdempotent = false;
                JsonNode retryMethods = retry.get("methods");
                if (retryMethods != null && retryMethods.isArray()) {
                    for (JsonNode method : retryMethods) {
                        if (method.isTextual() && Set.of("POST", "PUT", "PATCH", "DELETE").contains(method.textValue())) {
                            nonIdempotent = true;
                        }
                    }
                }
                if (nonIdempotent && (!retry.path("allowNonIdempotent").asBoolean(false)
                        || !retry.path("requireIdempotencyKey").asBoolean(false))) {
                    violations.add(violation("UNSAFE_NON_IDEMPOTENT_RETRY", "$.resiliencePolicies." + entry.getKey() + ".retry",
                            "non-idempotent retry requires explicit authorization and idempotency key"));
                }
                if (retry.path("jitterMillis").asLong() > retry.path("backoffMillis").asLong()) {
                    violations.add(violation("JITTER_EXCEEDS_BACKOFF", "$.resiliencePolicies." + entry.getKey() + ".retry.jitterMillis",
                            "jitter must not exceed backoff"));
                }
            }
        }
        JsonNode trafficPolicies = root.get("trafficPolicies");
        if (trafficPolicies != null && trafficPolicies.isObject()) {
            Iterator<Map.Entry<String, JsonNode>> traffic = trafficPolicies.fields();
            while (traffic.hasNext()) {
                Map.Entry<String, JsonNode> entry = traffic.next();
                if (!entry.getValue().isObject()) {
                    continue;
                }
                JsonNode bucket = entry.getValue().get("tokenBucket");
                if (bucket != null && bucket.isObject()
                        && bucket.path("requestedTokens").asLong() > bucket.path("burstCapacity").asLong()) {
                    violations.add(violation("TOKEN_COST_EXCEEDS_BUCKET", "$.trafficPolicies." + entry.getKey() + ".tokenBucket.requestedTokens",
                            "requested tokens must not exceed burst capacity"));
                }
            }
        }
    }

    /** 校验灰度关闭时比例必须归零，避免控制面状态与实际流量不一致。 */
    private static void collectCanarySemantics(JsonNode root, List<PolicyViolation> violations) {
        JsonNode canaryPolicies = root.get("canaryPolicies");
        if (canaryPolicies == null || !canaryPolicies.isObject()) {
            return;
        }
        Iterator<Map.Entry<String, JsonNode>> entries = canaryPolicies.fields();
        while (entries.hasNext()) {
            Map.Entry<String, JsonNode> entry = entries.next();
            JsonNode policy = entry.getValue();
            if (policy.isObject() && !policy.path("enabled").asBoolean(false)
                    && policy.path("percentageBasisPoints").asInt() != 0) {
                violations.add(violation("DISABLED_CANARY_HAS_PERCENTAGE", "$.canaryPolicies." + entry.getKey() + ".percentageBasisPoints",
                        "disabled canary policy must have zero percentage"));
            }
        }
    }

    /** 判断两个网关路径模式是否存在明确交集；精确路径和通配前缀均受保护。 */
    private static boolean pathsOverlap(String left, String right) {
        if (left.equals(right)) {
            return true;
        }
        String leftPrefix = wildcardPrefix(left);
        String rightPrefix = wildcardPrefix(right);
        return leftPrefix != null && right.startsWith(leftPrefix)
                || rightPrefix != null && left.startsWith(rightPrefix);
    }

    /** 取得通配模式的固定前缀，普通路径返回 null。 */
    private static String wildcardPrefix(String path) {
        int wildcard = path.indexOf('*');
        return wildcard < 0 ? null : path.substring(0, wildcard);
    }

    /** 判断两条路由的方法谓词是否相交；空方法集合按 contract 表示全部安全方法。 */
    private static boolean methodsOverlap(JsonNode left, JsonNode right) {
        if (!left.isArray() || !right.isArray() || left.isEmpty() || right.isEmpty()) {
            return true;
        }
        for (JsonNode leftMethod : left) {
            for (JsonNode rightMethod : right) {
                if (leftMethod.equals(rightMethod)) {
                    return true;
                }
            }
        }
        return false;
    }

    /** 按 JCS 排除 checksum 计算并比较声明摘要。 */
    private static void collectChecksumViolation(JsonNode root, List<PolicyViolation> violations) {
        if (!root.isObject()) {
            return;
        }
        JsonNode checksum = root.get("checksum");
        if (checksum == null) {
            violations.add(violation("CHECKSUM_REQUIRED", "$.checksum", "checksum is required before activation"));
            return;
        }
        if (!checksum.isTextual() || !checksum.textValue().matches("[a-f0-9]{64}")) {
            return;
        }
        try {
            if (!JcsCanonicalizer.checksumMatches(root, checksum.textValue())) {
                violations.add(violation("CHECKSUM_MISMATCH", "$.checksum", "checksum does not match canonical JSON"));
            }
        } catch (IllegalArgumentException exception) {
            violations.add(violation("CANONICALIZATION_FAILED", "$", "candidate cannot be canonicalized as JCS JSON"));
        }
    }

    /** 将 schema-valid JSON 映射为不可变领域包；所有 *Millis 明确转换为 Duration。 */
    private static RoutePolicyBundle mapBundle(JsonNode root) {
        List<GatewayRoutePolicy> routes = new ArrayList<>();
        for (JsonNode route : root.path("routes")) {
            routes.add(new GatewayRoutePolicy(route.path("routeId").asText(), URI.create(route.path("uri").asText()),
                    route.path("order").asInt(), textList(route.path("paths")), enumSet(route.path("methods"), HttpMethod.class),
                    route.path("stripPrefix").asInt(), route.path("securityPolicyRef").asText(), optionalText(route, "trafficPolicyRef"),
                    route.path("resiliencePolicyRef").asText(), optionalText(route, "canaryPolicyRef"),
                    mapProtocol(route.path("protocolPolicy")), mapLegacy(route.path("legacyCompatibility")), route.path("enabled").asBoolean()));
        }
        return new RoutePolicyBundle(root.path("version").asText(), OffsetDateTime.parse(root.path("issuedAt").asText()).toInstant(),
                root.path("checksum").asText(), routes, mapSecurityPolicies(root.path("securityPolicies")),
                mapTrafficPolicies(root.path("trafficPolicies")), mapResiliencePolicies(root.path("resiliencePolicies")),
                mapCanaryPolicies(root.path("canaryPolicies")), mapDefaults(root.path("defaults")));
    }

    /** 映射安全策略集合，不从 legacyCompatibility 读取加密开关。 */
    private static Map<String, SecurityPolicy> mapSecurityPolicies(JsonNode node) {
        Map<String, SecurityPolicy> result = new LinkedHashMap<>();
        node.fields().forEachRemaining(entry -> {
            JsonNode value = entry.getValue();
            result.put(entry.getKey(), new SecurityPolicy(enumValue(AuthenticationMode.class, value, "authenticationMode"),
                    textSet(value.path("requiredScopes")), textSet(value.path("requiredRoles")), textSet(value.path("allowedChannels")),
                    enumValue(SignatureMode.class, value, "signatureMode"), value.path("replayProtection").asBoolean(),
                    enumValue(EncryptionMode.class, value, "requestEncryptionMode"), enumValue(EncryptionMode.class, value, "responseEncryptionMode"),
                    value.path("internalRoute").asBoolean(), SecurityFailureMode.DENY));
        });
        return result;
    }

    /** 映射限流策略集合并把毫秒整数转换为领域 Duration。 */
    private static Map<String, TrafficPolicy> mapTrafficPolicies(JsonNode node) {
        Map<String, TrafficPolicy> result = new LinkedHashMap<>();
        node.fields().forEachRemaining(entry -> {
            JsonNode value = entry.getValue();
            JsonNode bucket = value.path("tokenBucket");
            List<QuotaWindow> quotas = new ArrayList<>();
            for (JsonNode quota : value.path("quotas")) {
                quotas.add(new QuotaWindow(Duration.ofMillis(quota.path("windowMillis").asLong()), quota.path("maximumRequests").asLong()));
            }
            JsonNode concurrency = value.path("localConcurrency");
            result.put(entry.getKey(), new TrafficPolicy(value.path("policyId").asText(),
                    enumList(value.path("dimensions"), TrafficDimension.class),
                    new TokenBucket(bucket.path("replenishRate").asDouble(), bucket.path("burstCapacity").asLong(), bucket.path("requestedTokens").asLong()),
                    quotas, enumValue(MissingKeyAction.class, value, "missingKeyAction"),
                    enumValue(BackendFailureMode.class, value, "backendFailureMode"),
                    new LocalConcurrencyPolicy(concurrency.path("maxConcurrent").asInt(),
                            Duration.ofMillis(concurrency.path("maxWaitMillis").asLong()), concurrency.path("maxQueue").asInt()), value.path("denyStatus").asInt()));
        });
        return result;
    }

    /** 映射韧性策略并保留 retry 的方法/状态/异常集合。 */
    private static Map<String, ResiliencePolicy> mapResiliencePolicies(JsonNode node) {
        Map<String, ResiliencePolicy> result = new LinkedHashMap<>();
        node.fields().forEachRemaining(entry -> {
            JsonNode value = entry.getValue();
            JsonNode circuit = value.path("circuitBreaker");
            JsonNode retry = value.path("retry");
            result.put(entry.getKey(), new ResiliencePolicy(Duration.ofMillis(value.path("connectTimeoutMillis").asLong()),
                    Duration.ofMillis(value.path("responseTimeoutMillis").asLong()),
                    new CircuitBreakerPolicy(circuit.path("slidingWindow").asInt(), circuit.path("failureThresholdBasisPoints").asInt(),
                            Duration.ofMillis(circuit.path("slowCallThresholdMillis").asLong()), Duration.ofMillis(circuit.path("openDurationMillis").asLong())),
                    new RetryPolicy(retry.path("maxAttempts").asInt(), enumSet(retry.path("methods"), HttpMethod.class),
                            integerSet(retry.path("statuses")), textSet(retry.path("exceptions")), Duration.ofMillis(retry.path("backoffMillis").asLong()),
                            Duration.ofMillis(retry.path("jitterMillis").asLong()), Duration.ofMillis(retry.path("totalBudgetMillis").asLong()),
                            retry.path("allowNonIdempotent").asBoolean(), retry.path("requireIdempotencyKey").asBoolean()),
                    enumValue(FallbackMode.class, value, "fallback"), optionalText(value, "bulkheadRef")));
        });
        return result;
    }

    /** 映射灰度策略与两个发布目标；versionLabel 只作为可选观测元数据。 */
    private static Map<String, CanaryPolicy> mapCanaryPolicies(JsonNode node) {
        Map<String, CanaryPolicy> result = new LinkedHashMap<>();
        node.fields().forEachRemaining(entry -> {
            JsonNode value = entry.getValue();
            result.put(entry.getKey(), new CanaryPolicy(value.path("policyId").asText(), value.path("enabled").asBoolean(),
                    value.path("percentageBasisPoints").asInt(), textSet(value.path("whitelistSubjects")), textSet(value.path("whitelistDevices")),
                    textSet(value.path("whitelistChannels")), enumList(value.path("hashKeyPriority"), CanaryHashKey.class),
                    value.path("stableSaltVersion").asText(), mapTarget(value.path("stableTarget")), mapTarget(value.path("canaryTarget")),
                    enumValue(MissingIdentityAction.class, value, "missingIdentityAction")));
        });
        return result;
    }

    /** 映射网关全局默认值，Discovery Locator 的 false 约束已在 schema/语义层执行。 */
    private static GatewayDefaults mapDefaults(JsonNode node) {
        return new GatewayDefaults(Duration.ofMillis(node.path("connectTimeoutMillis").asLong()),
                Duration.ofMillis(node.path("responseTimeoutMillis").asLong()), node.path("maxRequestBytes").asInt(),
                node.path("discoveryLocatorEnabled").asBoolean());
    }

    /** 映射灰度发布目标，缺失 versionLabel 时保持 null 而不是注入默认文本。 */
    private static ReleaseTarget mapTarget(JsonNode node) {
        Map<String, String> metadata = new LinkedHashMap<>();
        node.path("metadataSelector").fields().forEachRemaining(entry -> metadata.put(entry.getKey(), entry.getValue().asText()));
        return new ReleaseTarget(node.path("serviceId").asText(), metadata, optionalText(node, "versionLabel"));
    }

    /** 映射协议策略；协议对象不持有任何加密开关。 */
    private static ProtocolPolicy mapProtocol(JsonNode node) {
        return new ProtocolPolicy(node.path("streaming").asBoolean(), node.path("websocket").asBoolean(),
                node.path("maxRequestBytes").asInt(), node.path("maxResponseTransformBytes").asInt(),
                textSet(node.path("allowedRequestContentTypes")), textSet(node.path("responseTransformContentTypes")),
                node.path("responseCacheEnabled").asBoolean(), node.path("requestBodyRequired").asBoolean());
    }

    /** 映射旧协议表现开关，明确不读取 request/responseEncryptionMode。 */
    private static LegacyCompatibility mapLegacy(JsonNode node) {
        return new LegacyCompatibility(node.path("legacyErrorEnvelope").asBoolean(),
                node.path("legacyIdentityHeaders").asBoolean(), node.path("forceHttp200Errors").asBoolean());
    }

    /** 返回合法的候选元数据；不可读时按契约返回空 Optional。 */
    private static Optional<String> readableVersion(JsonNode root) {
        try {
            return root.path("version").isTextual() ? Optional.of(DomainValidation.policyVersion(root.path("version").textValue())) : Optional.empty();
        } catch (IllegalArgumentException exception) {
            return Optional.empty();
        }
    }

    /** 返回格式正确的原始小写摘要；不做大小写或空白修正。 */
    private static Optional<String> readableChecksum(JsonNode root) {
        try {
            return root.path("checksum").isTextual() ? Optional.of(DomainValidation.sha256Checksum(root.path("checksum").textValue())) : Optional.empty();
        } catch (IllegalArgumentException exception) {
            return Optional.empty();
        }
    }

    /** 将 nullable 校验列表封装为 invalid 结果，排序由 ValidationResult 契约统一完成。 */
    private static ValidationResult invalid(Optional<String> version, Optional<String> checksum, List<PolicyViolation> violations) {
        return new ValidationResult(false, version, checksum, violations.isEmpty()
                ? List.of(violation("INTERNAL_VALIDATION_STATE", "$", "invalid result requires a violation")) : violations);
    }

    /** 创建固定文本的非敏感违规。 */
    private static PolicyViolation violation(String code, String path, String message) {
        return new PolicyViolation(code, path, message);
    }

    /** 读取可选文本字段，不对 JSON 缺省字段注入默认值。 */
    private static String optionalText(JsonNode node, String field) {
        JsonNode value = node.get(field);
        return value == null ? null : value.asText();
    }

    /** 读取文本数组为有序集合/列表使用的中间 List。 */
    private static List<String> textList(JsonNode node) {
        List<String> result = new ArrayList<>();
        node.forEach(value -> result.add(value.asText()));
        return result;
    }

    /** 读取文本数组为保持输入顺序的集合。 */
    private static Set<String> textSet(JsonNode node) {
        return new LinkedHashSet<>(textList(node));
    }

    /** 读取整数数组为不可重复的有序集合。 */
    private static Set<Integer> integerSet(JsonNode node) {
        Set<Integer> result = new LinkedHashSet<>();
        node.forEach(value -> result.add(value.asInt()));
        return result;
    }

    /** 将 JSON 文本数组转换为指定领域枚举集合。 */
    private static <E extends Enum<E>> Set<E> enumSet(JsonNode node, Class<E> type) {
        Set<E> result = EnumSet.noneOf(type);
        node.forEach(value -> result.add(Enum.valueOf(type, value.asText())));
        return result;
    }

    /** 将 JSON 文本数组转换为保持数组顺序的领域枚举列表。 */
    private static <E extends Enum<E>> List<E> enumList(JsonNode node, Class<E> type) {
        List<E> result = new ArrayList<>();
        node.forEach(value -> result.add(Enum.valueOf(type, value.asText())));
        return result;
    }

    /** 从对象的字段读取领域枚举值。 */
    private static <E extends Enum<E>> E enumValue(Class<E> type, JsonNode object, String field) {
        return Enum.valueOf(type, object.path(field).asText());
    }

    /** 已启用路由的路径与方法谓词，用于只报告跨路由的实际匹配冲突。 */
    private record RoutePath(String path, JsonNode methods) {}

    /** 一次校验的安全结果与仅在成功时存在的领域包，禁止作为外部发布载荷。 */
    private record Evaluation(ValidationResult result, RoutePolicyBundle bundle) {}
}
