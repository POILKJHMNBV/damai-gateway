package com.damai.gateway.application.port.out;

import com.damai.gateway.domain.access.CredentialVersion;

import java.time.Duration;
import java.util.concurrent.CompletionStage;

/**
 * 一次性请求标识占用端口；实现必须提供原子占用和有限 TTL，应用层不依赖具体状态存储。
 */
public interface ReplayNonceStore {

    /**
     * 异步原子占用一次性请求标识。
     *
     * @param channelId 渠道标识
     * @param credentialVersion 参与隔离的凭证版本
     * @param replayMarker 待占用的一次性请求标识，不得写日志
     * @param ttl 占用保留时长，必须为正
     * @return true 表示本次成功占用，false 表示已被占用
     */
    CompletionStage<Boolean> reserve(
            String channelId, CredentialVersion credentialVersion, String replayMarker, Duration ttl);
}
