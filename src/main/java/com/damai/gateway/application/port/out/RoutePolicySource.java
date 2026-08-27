package com.damai.gateway.application.port.out;

import com.damai.gateway.domain.routing.RoutePolicyBundle;

import java.util.Optional;
import java.util.concurrent.CompletionStage;

/**
 * 路由策略来源端口；应用层只依赖已解析的不可变策略包，不感知配置中心协议。
 */
public interface RoutePolicySource {

    /**
     * 异步读取当前可用的最新策略包。
     *
     * @return 包含策略包的结果；没有可用版本时返回 empty，失败通过异常完成
     */
    CompletionStage<Optional<RoutePolicyBundle>> loadLatest();
}
