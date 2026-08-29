package com.damai.gateway.domain.routing;

import com.damai.gateway.domain.DomainValidation;
import com.damai.gateway.domain.DomainLimits;
import com.damai.gateway.domain.access.SecurityPolicy;
import com.damai.gateway.domain.release.CanaryPolicy;
import com.damai.gateway.domain.traffic.TrafficPolicy;

import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 控制面一次原子发布的完整不可变策略包；构造成功表示路由引用和关键安全组合自洽。
 *
 * @param version SemVer 2.0.0 策略包版本
 * @param issuedAt 发布时间
 * @param checksum 去除 checksum 字段后的 canonical JSON 的小写 SHA-256
 * @param routes 显式路由列表，routeId 必须唯一
 * @param securityPolicies 安全策略映射
 * @param trafficPolicies 流量策略映射
 * @param resiliencePolicies 韧性策略映射
 * @param canaryPolicies 灰度策略映射
 * @param defaults 网关运行默认值
 */
public record RoutePolicyBundle(
        String version,
        Instant issuedAt,
        String checksum,
        List<GatewayRoutePolicy> routes,
        Map<String, SecurityPolicy> securityPolicies,
        Map<String, TrafficPolicy> trafficPolicies,
        Map<String, ResiliencePolicy> resiliencePolicies,
        Map<String, CanaryPolicy> canaryPolicies,
        GatewayDefaults defaults) {

    /** 创建完整策略包并校验所有路由的引用完整性和协议安全约束。 */
    public RoutePolicyBundle {
        version = DomainValidation.policyVersion(version);
        if (issuedAt == null) {
            throw new IllegalArgumentException("issuedAt must not be null");
        }
        checksum = DomainValidation.sha256Checksum(checksum);
        routes = DomainValidation.immutableList("routes", routes);
        securityPolicies = DomainValidation.immutableMap("securityPolicies", securityPolicies);
        trafficPolicies = DomainValidation.immutableMap("trafficPolicies", trafficPolicies);
        resiliencePolicies = DomainValidation.immutableMap("resiliencePolicies", resiliencePolicies);
        canaryPolicies = DomainValidation.immutableMap("canaryPolicies", canaryPolicies);
        DomainValidation.maximumSize("routes", routes.size(), DomainLimits.MAX_ROUTES);
        DomainValidation.maximumSize(
                "securityPolicies", securityPolicies.size(), DomainLimits.MAX_POLICIES_PER_TYPE);
        DomainValidation.maximumSize(
                "trafficPolicies", trafficPolicies.size(), DomainLimits.MAX_POLICIES_PER_TYPE);
        DomainValidation.maximumSize(
                "resiliencePolicies", resiliencePolicies.size(), DomainLimits.MAX_POLICIES_PER_TYPE);
        DomainValidation.maximumSize(
                "canaryPolicies", canaryPolicies.size(), DomainLimits.MAX_POLICIES_PER_TYPE);
        if (defaults == null) {
            throw new IllegalArgumentException("defaults must not be null");
        }
        // map key 是唯一的外部引用名，必须与内部 policyId 相同，避免两套标识指向不同策略。
        trafficPolicies.forEach((key, policy) -> {
            if (!key.equals(policy.policyId())) {
                throw new IllegalArgumentException("traffic policy map key must equal policyId: " + key);
            }
        });
        canaryPolicies.forEach((key, policy) -> {
            if (!key.equals(policy.policyId())) {
                throw new IllegalArgumentException("canary policy map key must equal policyId: " + key);
            }
        });
        // 策略包必须整体自洽后才能原子激活，不能把引用校验推迟到请求路径。
        Set<String> routeIds = new HashSet<>();
        for (GatewayRoutePolicy route : routes) {
            if (!routeIds.add(route.routeId())) {
                throw new IllegalArgumentException("routeId must be unique: " + route.routeId());
            }
            if (!securityPolicies.containsKey(route.securityPolicyRef())) {
                throw new IllegalArgumentException("missing security policy: " + route.securityPolicyRef());
            }
            SecurityPolicy securityPolicy = securityPolicies.get(route.securityPolicyRef());
            // 请求解密和响应加密都需要聚合 Body；流式协议必须保持帧/背压语义，不能进入转换链。
            if ((route.protocolPolicy().streaming() || route.protocolPolicy().websocket())
                    && (securityPolicy.requestEncryptionMode() != com.damai.gateway.domain.access.EncryptionMode.NONE
                            || securityPolicy.responseEncryptionMode()
                                    != com.damai.gateway.domain.access.EncryptionMode.NONE)) {
                throw new IllegalArgumentException("streaming routes cannot enable body encryption");
            }
            if (!resiliencePolicies.containsKey(route.resiliencePolicyRef())) {
                throw new IllegalArgumentException("missing resilience policy: " + route.resiliencePolicyRef());
            }
            if (route.trafficPolicyRef() != null && !trafficPolicies.containsKey(route.trafficPolicyRef())) {
                throw new IllegalArgumentException("missing traffic policy: " + route.trafficPolicyRef());
            }
            if (route.canaryPolicyRef() != null && !canaryPolicies.containsKey(route.canaryPolicyRef())) {
                throw new IllegalArgumentException("missing canary policy: " + route.canaryPolicyRef());
            }
        }
    }

    /** 返回不可修改的路由列表。 */
    @Override
    public List<GatewayRoutePolicy> routes() {
        return List.copyOf(routes);
    }

    /** 返回不可修改的安全策略映射。 */
    @Override
    public Map<String, SecurityPolicy> securityPolicies() {
        return Map.copyOf(securityPolicies);
    }

    /** 返回不可修改的流量策略映射。 */
    @Override
    public Map<String, TrafficPolicy> trafficPolicies() {
        return Map.copyOf(trafficPolicies);
    }

    /** 返回不可修改的韧性策略映射。 */
    @Override
    public Map<String, ResiliencePolicy> resiliencePolicies() {
        return Map.copyOf(resiliencePolicies);
    }

    /** 返回不可修改的灰度策略映射。 */
    @Override
    public Map<String, CanaryPolicy> canaryPolicies() {
        return Map.copyOf(canaryPolicies);
    }
}
