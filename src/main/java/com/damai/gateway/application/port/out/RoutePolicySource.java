package com.damai.gateway.application.port.out;

import java.util.Optional;
import java.util.concurrent.CompletionStage;

/**
 * 路由策略来源端口；来源只能提供原始 JSON 文本，必须经过入站候选边界和校验用例后才能构造成领域策略包。
 */
public interface RoutePolicySource {

    /**
     * 异步读取当前可用的最新原始策略 JSON。
     *
     * @return 包含原始 JSON 的结果；没有可用版本时返回 empty，失败通过异常完成
     */
    CompletionStage<Optional<String>> loadLatest();
}
