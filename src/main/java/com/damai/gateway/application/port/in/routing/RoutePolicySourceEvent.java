package com.damai.gateway.application.port.in.routing;

import java.util.Objects;
import java.util.Optional;

/**
 * 来源适配器交给配置入站边界的框架无关事件。
 *
 * <p>事件只携带有界、不可信的 {@link RoutePolicyCandidate} 和来源状态，不包含领域策略、
 * 校验结论或运行时快照。`AVAILABLE` 必须携带候选，其他状态不得携带候选；序号只表达
 * 当前进程内同一 source 的到达顺序，不能作为持久化 revision 或安全版本使用。</p>
 *
 * @param sourceId 有界、非敏感的来源标识，长度 1～256 字符
 * @param sequence 当前 source 进程内严格递增的到达序号，必须为正数
 * @param status raw source 状态，不代表发布结果
 * @param candidate 仅 AVAILABLE 状态存在的有界不可信候选
 */
public record RoutePolicySourceEvent(
        String sourceId,
        long sequence,
        RoutePolicySourceEventStatus status,
        Optional<RoutePolicyCandidate> candidate) {

    /** 创建来源事件并强制状态与候选载荷一致。 */
    public RoutePolicySourceEvent {
        Objects.requireNonNull(sourceId, "sourceId must not be null");
        sourceId = sourceId.trim();
        if (sourceId.isEmpty() || sourceId.length() > 256) {
            throw new IllegalArgumentException("sourceId length must be between 1 and 256");
        }
        if (sequence <= 0) {
            throw new IllegalArgumentException("sequence must be positive");
        }
        Objects.requireNonNull(status, "status must not be null");
        Objects.requireNonNull(candidate, "candidate must not be null");
        if ((status == RoutePolicySourceEventStatus.AVAILABLE) != candidate.isPresent()) {
            throw new IllegalArgumentException("only AVAILABLE source events must carry a candidate");
        }
    }

    /** 创建携带有界不可信候选的可用事件。 */
    public static RoutePolicySourceEvent available(
            String sourceId, long sequence, RoutePolicyCandidate candidate) {
        return new RoutePolicySourceEvent(
                sourceId, sequence, RoutePolicySourceEventStatus.AVAILABLE, Optional.of(candidate));
    }

    /** 创建不携带候选的来源状态事件。 */
    public static RoutePolicySourceEvent withoutCandidate(
            String sourceId, long sequence, RoutePolicySourceEventStatus status) {
        return new RoutePolicySourceEvent(sourceId, sequence, status, Optional.empty());
    }
}
