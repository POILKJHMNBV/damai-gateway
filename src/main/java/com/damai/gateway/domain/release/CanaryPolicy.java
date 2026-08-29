package com.damai.gateway.domain.release;

import com.damai.gateway.domain.DomainValidation;
import com.damai.gateway.domain.DomainLimits;

import java.util.List;
import java.util.Set;

/**
 * 确定性且有界的灰度路由策略；白名单优先，随后按稳定身份执行基点分桶。
 *
 * @param policyId 稳定灰度策略标识
 * @param enabled 是否启用灰度
 * @param percentageBasisPoints 灰度比例，单位为基点，范围 0～10000
 * @param whitelistSubjects 主体白名单
 * @param whitelistDevices 设备白名单
 * @param whitelistChannels 渠道白名单
 * @param hashKeyPriority 稳定身份键选择优先级
 * @param stableSaltVersion 分桶盐版本，变更会重新分桶
 * @param stableTarget 稳定版本发布目标
 * @param canaryTarget 灰度版本发布目标
 * @param missingIdentityAction 缺少稳定身份时的处置方式
 */
public record CanaryPolicy(
        String policyId,
        boolean enabled,
        int percentageBasisPoints,
        Set<String> whitelistSubjects,
        Set<String> whitelistDevices,
        Set<String> whitelistChannels,
        List<CanaryHashKey> hashKeyPriority,
        String stableSaltVersion,
        ReleaseTarget stableTarget,
        ReleaseTarget canaryTarget,
        MissingIdentityAction missingIdentityAction) {

    /** 创建灰度策略并校验比例、身份键、目标及开关一致性。 */
    public CanaryPolicy {
        policyId = DomainValidation.requiredText("policyId", policyId);
        if (percentageBasisPoints < 0 || percentageBasisPoints > 10_000) {
            throw new IllegalArgumentException("percentageBasisPoints must be 0..10000");
        }
        whitelistSubjects = textSet("whitelistSubjects", whitelistSubjects);
        whitelistDevices = textSet("whitelistDevices", whitelistDevices);
        whitelistChannels = textSet("whitelistChannels", whitelistChannels);
        DomainValidation.maximumSize(
                "whitelistSubjects", whitelistSubjects.size(), DomainLimits.MAX_CANARY_WHITELIST_ENTRIES);
        DomainValidation.maximumSize(
                "whitelistDevices", whitelistDevices.size(), DomainLimits.MAX_CANARY_WHITELIST_ENTRIES);
        DomainValidation.maximumSize(
                "whitelistChannels", whitelistChannels.size(), DomainLimits.MAX_CANARY_WHITELIST_ENTRIES);
        hashKeyPriority = DomainValidation.immutableList("hashKeyPriority", hashKeyPriority);
        if (hashKeyPriority.isEmpty() || hashKeyPriority.stream().anyMatch(key -> key == null)) {
            throw new IllegalArgumentException("hashKeyPriority must not be empty");
        }
        if (new java.util.HashSet<>(hashKeyPriority).size() != hashKeyPriority.size()) {
            throw new IllegalArgumentException("hashKeyPriority must be unique");
        }
        DomainValidation.maximumSize(
                "hashKeyPriority", hashKeyPriority.size(), CanaryHashKey.values().length);
        stableSaltVersion = DomainValidation.requiredText("stableSaltVersion", stableSaltVersion);
        if (stableTarget == null || canaryTarget == null || missingIdentityAction == null) {
            throw new IllegalArgumentException("canary targets and missing identity action are required");
        }
        // 关闭灰度必须同时归零比例，避免控制面显示关闭但仍有流量进入灰度版本。
        if (!enabled && percentageBasisPoints != 0) {
            throw new IllegalArgumentException("disabled canary policy must have zero percentage");
        }
    }

    /** 复制并规范化白名单，拒绝空白身份值。 */
    private static Set<String> textSet(String field, Set<String> values) {
        Set<String> copy = DomainValidation.immutableSet(field, values);
        if (copy.stream().anyMatch(value -> value.isBlank())) {
            throw new IllegalArgumentException(field + " must not contain blank values");
        }
        return copy.stream().map(String::trim).collect(java.util.stream.Collectors.toUnmodifiableSet());
    }

    /** 返回不可修改的主体白名单。 */
    @Override
    public Set<String> whitelistSubjects() {
        return Set.copyOf(whitelistSubjects);
    }

    /** 返回不可修改的设备白名单。 */
    @Override
    public Set<String> whitelistDevices() {
        return Set.copyOf(whitelistDevices);
    }

    /** 返回不可修改的渠道白名单。 */
    @Override
    public Set<String> whitelistChannels() {
        return Set.copyOf(whitelistChannels);
    }

    /** 返回保持配置顺序的不可修改身份键优先级。 */
    @Override
    public List<CanaryHashKey> hashKeyPriority() {
        return List.copyOf(hashKeyPriority);
    }
}
