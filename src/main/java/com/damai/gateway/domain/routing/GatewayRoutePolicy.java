package com.damai.gateway.domain.routing;

import com.damai.gateway.domain.DomainValidation;
import com.damai.gateway.domain.DomainLimits;
import java.net.URI;
import java.util.List;
import java.util.Set;

/**
 * 控制面显式发布的单条路由策略，禁止使用不受信任的目标协议或隐式暴露服务。
 *
 * @param routeId 稳定且唯一的路由标识
 * @param uri 下游目标，只允许 {@code lb://} 或 {@code https://}
 * @param order 路由匹配顺序，数值越小优先级越高
 * @param paths 至少一个以斜杠开头的路径模式
     * @param methods 允许的 HTTP 方法集合，空集合表示所有安全方法；CONNECT/TRACE 默认拒绝
 * @param stripPrefix 转发前移除的路径段数量
 * @param securityPolicyRef 必需安全策略引用
 * @param trafficPolicyRef 可选流量策略引用
 * @param resiliencePolicyRef 必需韧性策略引用
 * @param canaryPolicyRef 可选灰度策略引用
 * @param protocolPolicy 报文与流式协议策略
 * @param legacyCompatibility 旧客户端兼容策略
 * @param enabled 是否发布该路由
 */
public record GatewayRoutePolicy(
        String routeId,
        URI uri,
        int order,
        List<String> paths,
        Set<HttpMethod> methods,
        int stripPrefix,
        String securityPolicyRef,
        String trafficPolicyRef,
        String resiliencePolicyRef,
        String canaryPolicyRef,
        ProtocolPolicy protocolPolicy,
        LegacyCompatibility legacyCompatibility,
        boolean enabled) {

    /** 创建路由并校验目标 URI、路径、策略引用及流式安全组合。 */
    public GatewayRoutePolicy {
        routeId = DomainValidation.requiredText("routeId", routeId);
        if (uri == null || uri.getScheme() == null) {
            throw new IllegalArgumentException("uri must have a scheme");
        }
        String scheme = uri.getScheme().toLowerCase(java.util.Locale.ROOT);
        // 仅允许服务发现或 TLS 目标，禁止 file/http 等协议越过网关信任边界。
        if (!(scheme.equals("lb") || scheme.equals("https"))) {
            throw new IllegalArgumentException("uri scheme must be lb or https");
        }
        if (uri.getHost() == null || uri.getHost().isBlank() || uri.getUserInfo() != null
                || uri.getFragment() != null || uri.getQuery() != null) {
            throw new IllegalArgumentException("uri must have a host and must not contain user info, query or fragment");
        }
        paths = DomainValidation.immutableList("paths", paths);
        if (paths.isEmpty() || paths.stream().anyMatch(path -> path.isBlank() || !path.startsWith("/"))) {
            throw new IllegalArgumentException("paths must contain at least one absolute path pattern");
        }
        DomainValidation.maximumSize("paths", paths.size(), DomainLimits.MAX_PATHS_PER_ROUTE);
        methods = DomainValidation.immutableSet("methods", methods);
        // CONNECT/TRACE 没有经规格批准的内部使用场景，默认拒绝以免意外开放隧道或诊断能力。
        if (methods.stream().anyMatch(method -> method == HttpMethod.CONNECT || method == HttpMethod.TRACE)) {
            throw new IllegalArgumentException("CONNECT and TRACE are not allowed by default");
        }
        stripPrefix = DomainValidation.boundedInt("stripPrefix", stripPrefix, 0, 10);
        order = DomainValidation.boundedInt("order", order, -10_000, 10_000);
        securityPolicyRef = DomainValidation.requiredText("securityPolicyRef", securityPolicyRef);
        resiliencePolicyRef = DomainValidation.requiredText("resiliencePolicyRef", resiliencePolicyRef);
        if (protocolPolicy == null || legacyCompatibility == null) {
            throw new IllegalArgumentException("protocol and legacy policies are required");
        }
        trafficPolicyRef = DomainValidation.optionalText("trafficPolicyRef", trafficPolicyRef);
        canaryPolicyRef = DomainValidation.optionalText("canaryPolicyRef", canaryPolicyRef);
    }

    /**
     * 创建默认启用的路由策略。
     *
     * @param routeId 路由标识
     * @param uri 下游目标
     * @param order 匹配顺序
     * @param paths 路径模式
     * @param methods HTTP 方法集合
     * @param stripPrefix 移除的路径段数
     * @param securityPolicyRef 安全策略引用
     * @param trafficPolicyRef 可选流量策略引用
     * @param resiliencePolicyRef 韧性策略引用
     * @param canaryPolicyRef 可选灰度策略引用
     * @param protocolPolicy 协议策略
     * @param legacyCompatibility 兼容策略
     */
    public GatewayRoutePolicy(
            String routeId,
            URI uri,
            int order,
            List<String> paths,
            Set<HttpMethod> methods,
            int stripPrefix,
            String securityPolicyRef,
            String trafficPolicyRef,
            String resiliencePolicyRef,
            String canaryPolicyRef,
            ProtocolPolicy protocolPolicy,
            LegacyCompatibility legacyCompatibility) {
        this(routeId, uri, order, paths, methods, stripPrefix, securityPolicyRef, trafficPolicyRef,
                resiliencePolicyRef, canaryPolicyRef, protocolPolicy, legacyCompatibility, true);
    }

    /** 返回不可修改的路径模式列表。 */
    @Override
    public List<String> paths() {
        return List.copyOf(paths);
    }

    /** 返回不可修改的 HTTP 方法集合。 */
    @Override
    public Set<HttpMethod> methods() {
        return Set.copyOf(methods);
    }
}
