package com.damai.gateway.application.port.out;

import com.damai.gateway.domain.access.ChannelCredentialSet;

import java.time.Instant;
import java.util.Optional;
import java.util.concurrent.CompletionStage;

/**
 * 渠道凭证查询端口；应用层只接收指定时刻可用的版本化凭证引用。
 */
public interface ChannelCredentialProvider {

    /**
     * 异步查询渠道在指定时刻可使用的凭证版本。
     *
     * @param channelId 渠道标识
     * @param at 判断有效窗口的时间点
     * @return 可用凭证；没有匹配版本时返回 empty
     */
    CompletionStage<Optional<ChannelCredentialSet>> find(String channelId, Instant at);
}
