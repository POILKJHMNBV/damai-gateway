package com.damai.gateway.domain.release;

import com.damai.gateway.domain.DomainValidation;
import com.damai.gateway.domain.DomainLimits;

import java.util.Map;

/**
 * 灰度决策选中的下游服务实例集合条件。
 *
 * @param serviceId 服务发现中的稳定服务标识
 * @param metadataSelector 实例元数据精确匹配条件
 * @param versionLabel 可选发布版本标签，主要用于观测与审计
 */
public record ReleaseTarget(String serviceId, Map<String, String> metadataSelector, String versionLabel) {

    /** 创建发布目标并拒绝空白的元数据键值。 */
    public ReleaseTarget {
        serviceId = DomainValidation.requiredText("serviceId", serviceId);
        metadataSelector = DomainValidation.immutableMap("metadataSelector", metadataSelector);
        DomainValidation.maximumSize(
                "metadataSelector", metadataSelector.size(), DomainLimits.MAX_METADATA_SELECTORS);
        versionLabel = DomainValidation.optionalText("versionLabel", versionLabel);
        // 空白选择条件可能意外匹配全部实例，因此在策略激活前拒绝。
        if (metadataSelector.entrySet().stream()
                .anyMatch(entry -> entry.getKey().isBlank() || entry.getValue().isBlank())) {
            throw new IllegalArgumentException("metadataSelector must not contain blank entries");
        }
    }

    /** 创建不额外携带观测版本标签的发布目标。 */
    public ReleaseTarget(String serviceId, Map<String, String> metadataSelector) {
        this(serviceId, metadataSelector, null);
    }

    /** 返回不可修改的实例元数据选择条件。 */
    @Override
    public Map<String, String> metadataSelector() {
        return Map.copyOf(metadataSelector);
    }
}
