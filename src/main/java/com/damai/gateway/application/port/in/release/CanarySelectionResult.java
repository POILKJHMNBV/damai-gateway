package com.damai.gateway.application.port.in.release;

import com.damai.gateway.domain.release.ReleaseTarget;

import java.util.Objects;

/**
 * 灰度选择结果；目标是已配置的发布目标，决策码用于低基数观测。
 *
 * @param target 被选中的稳定版或灰度版目标
 * @param canary 是否选择灰度目标
 * @param decisionCode 稳定选择决策码
 */
public record CanarySelectionResult(ReleaseTarget target, boolean canary, String decisionCode) {

    /** 创建灰度结果并拒绝缺少目标或决策码的结果。 */
    public CanarySelectionResult {
        if (target == null) {
            throw new IllegalArgumentException("target must not be null");
        }
        Objects.requireNonNull(decisionCode, "decisionCode must not be null");
        if (decisionCode.isBlank()) {
            throw new IllegalArgumentException("decisionCode must not be blank");
        }
        decisionCode = decisionCode.trim();
    }
}
