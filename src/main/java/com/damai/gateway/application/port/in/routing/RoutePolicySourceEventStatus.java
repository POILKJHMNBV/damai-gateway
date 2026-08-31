package com.damai.gateway.application.port.in.routing;

/**
 * 路由策略来源事件状态；只描述不可信 raw source 的可用性，不代表校验或激活结果。
 */
public enum RoutePolicySourceEventStatus {

    /** source 提供了一个有界候选；候选仍必须经过完整校验和发布编排。 */
    AVAILABLE,

    /** source 当前为空；不得用空文档替换现有运行时快照。 */
    EMPTY,

    /** source 输入因边界或编码问题被拒绝；原有有界值保持不变。 */
    REJECTED,

    /** source 本身不可用；后续协调必须保留当前有效快照并记录失败。 */
    UNAVAILABLE
}
