package com.damai.gateway.domain.traffic;

import com.damai.gateway.domain.DomainValidation;
import com.damai.gateway.domain.DomainLimits;

import java.time.Duration;

/**
 * 一个固定时间窗口内的最大请求配额。
 *
 * @param window 配额统计窗口，必须大于零
 * @param maximumRequests 窗口内允许的最大请求数
 */
public record QuotaWindow(Duration window, long maximumRequests) {

    /** 创建并校验正向窗口和正数配额。 */
    public QuotaWindow {
        window = DomainValidation.boundedDuration(
                "window", window, false, DomainLimits.MAX_QUOTA_WINDOW);
        maximumRequests = DomainValidation.boundedLong(
                "maximumRequests", maximumRequests, 1, DomainLimits.MAX_TOKEN_OR_QUOTA);
    }
}
