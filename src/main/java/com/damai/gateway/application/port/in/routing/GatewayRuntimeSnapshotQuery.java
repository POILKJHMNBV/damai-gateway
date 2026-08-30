package com.damai.gateway.application.port.in.routing;

import com.damai.gateway.application.model.GatewayRuntimeSnapshot;

import java.util.Optional;

/**
 * 当前运行时策略快照的只读入站端口；未完成首次激活时显式返回 empty，不制造默认策略。
 */
public interface GatewayRuntimeSnapshotQuery {

    /**
     * 读取当前不可变快照；调用方应在请求开始时读取一次并在整个请求中复用同一对象。
     *
     * @return 当前快照，尚未初始化时为空
     */
    Optional<GatewayRuntimeSnapshot> currentSnapshot();

    /** 提供简短的只读别名，仍然返回同一次原子引用读取结果。 */
    default Optional<GatewayRuntimeSnapshot> current() {
        return currentSnapshot();
    }
}
