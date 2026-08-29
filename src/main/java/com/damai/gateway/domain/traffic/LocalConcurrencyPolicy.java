package com.damai.gateway.domain.traffic;

import com.damai.gateway.domain.DomainValidation;
import com.damai.gateway.domain.DomainLimits;

import java.time.Duration;

/**
 * 单实例非阻塞并发隔离参数；具体适配器必须使用 Reactor 取消语义释放许可。
 *
 * @param maxConcurrent 最大并发请求数，必须大于零
 * @param maxWait 获取许可的最长等待时间，允许为零
 * @param maxQueue 最大有界等待队列长度
 */
public record LocalConcurrencyPolicy(int maxConcurrent, Duration maxWait, int maxQueue) {

    /** 创建并校验并发、等待时间和队列上限。 */
    public LocalConcurrencyPolicy {
        maxConcurrent = DomainValidation.boundedInt(
                "maxConcurrent", maxConcurrent, 1, DomainLimits.MAX_LOCAL_CONCURRENT);
        maxWait = DomainValidation.boundedDuration(
                "maxWait", maxWait, true, DomainLimits.MAX_LOCAL_WAIT);
        maxQueue = DomainValidation.boundedInt("maxQueue", maxQueue, 0, DomainLimits.MAX_LOCAL_QUEUE);
    }
}
