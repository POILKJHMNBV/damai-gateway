package com.damai.gateway.application.service.routing;

import com.damai.gateway.application.port.in.routing.RoutePolicyCandidate;
import com.damai.gateway.domain.DomainValidation;
import com.damai.gateway.domain.routing.RoutePolicyBundle;

import java.nio.charset.StandardCharsets;
import java.util.Objects;

/**
 * 服务器完整校验后签发的策略文档；它把未改写的原始 JSON 与不可变领域包绑定，
 * 作为 PUBLISH 的唯一可信载荷。
 *
 * <p>构造器和签发入口不对普通调用方开放；只有校验用例所在边界可以创建该产物。
 * 因此普通 {@link RoutePolicyBundle} 只代表结构自洽的领域值，不能冒充通过 schema、
 * 语义和 JCS/checksum 全量校验的文档。</p>
 *
 * @param rawJson 经边界限制的原始 UTF-8 JSON，必须保持字节内容不变
 * @param bundle 已完成映射且不可变的领域策略包
 * @param version 校验时确认的严格 SemVer 版本
 * @param checksum 校验时确认的小写 SHA-256 校验和
 */
final class ValidatedRoutePolicyDocument {

    /** 原始策略文档的最大 UTF-8 字节数，与候选和持久化文档一致。 */
    static final int MAX_UTF8_BYTES = RoutePolicyCandidate.MAX_UTF8_BYTES;

    private final String rawJson;
    private final RoutePolicyBundle bundle;
    private final String version;
    private final String checksum;

    /** 仅允许同一入站校验边界签发可信产物，防止普通 bundle 构造被当作校验凭据。 */
    ValidatedRoutePolicyDocument(
            RoutePolicyCandidate candidate, RoutePolicyBundle bundle, String version, String checksum) {
        Objects.requireNonNull(candidate, "candidate must not be null");
        this.rawJson = candidate.json();
        this.bundle = Objects.requireNonNull(bundle, "bundle must not be null");
        this.version = DomainValidation.policyVersion(version);
        this.checksum = DomainValidation.sha256Checksum(checksum);
        if (!this.version.equals(bundle.version()) || !this.checksum.equals(bundle.checksum())) {
            throw new IllegalArgumentException("validated metadata must match the mapped bundle");
        }
        if (rawJson.getBytes(StandardCharsets.UTF_8).length > MAX_UTF8_BYTES) {
            throw new IllegalArgumentException("rawJson exceeds the maximum validated document size");
        }
    }

    /**
     * 由完整 schema、语义、映射和 JCS/checksum 校验器签发文档；该方法只在本包可见。
     * 回滚恢复必须重新得到新的签发产物，不能从 bundle 反向生成原始 JSON。
     */
    static ValidatedRoutePolicyDocument issueFromValidator(
            RoutePolicyCandidate candidate, RoutePolicyBundle bundle, String version, String checksum) {
        return new ValidatedRoutePolicyDocument(candidate, bundle, version, checksum);
    }

    /** 返回未经序列化改写的原始 JSON；调用方不得把它当作新的校验结果。 */
    public String rawJson() {
        return rawJson;
    }

    /** 返回已完成完整校验映射的不可变领域策略包。 */
    public RoutePolicyBundle bundle() {
        return bundle;
    }

    /** 返回校验时确认的版本。 */
    public String version() {
        return version;
    }

    /** 返回校验时确认的 checksum。 */
    public String checksum() {
        return checksum;
    }

    /** 原始策略可能包含秘密，诊断文本只能输出安全元数据。 */
    @Override
    public String toString() {
        return "ValidatedRoutePolicyDocument[version=" + version + ", checksum=" + checksum
                + ", rawJson=[REDACTED], bundlePresent=true]";
    }
}
