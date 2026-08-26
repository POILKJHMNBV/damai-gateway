package com.damai.gateway.domain.traffic;

import com.damai.gateway.domain.DomainValidation;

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
        window = DomainValidation.duration("window", window, false);
        maximumRequests = DomainValidation.positive("maximumRequests", maximumRequests);
    }
}
