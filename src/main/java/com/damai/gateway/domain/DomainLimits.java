package com.damai.gateway.domain;

import java.time.Duration;

/**
 * 策略控制面的统一硬上限；schema、领域模型和后续适配器必须使用相同数值。
 * 这些上限是安全准入边界，不是运行时默认值，禁止由外部策略提高。
 */
public final class DomainLimits {

    /** 单个策略包最多路由数。 */
    public static final int MAX_ROUTES = 1_000;
    /** 每类策略映射最多条目数。 */
    public static final int MAX_POLICIES_PER_TYPE = 1_000;
    /** 单条路由最多路径模式数。 */
    public static final int MAX_PATHS_PER_ROUTE = 16;
    /** 单个权限、渠道或 Content-Type 集合最多条目数。 */
    public static final int MAX_SMALL_COLLECTION_ENTRIES = 64;
    /** 单条策略最多配额窗口数。 */
    public static final int MAX_QUOTA_WINDOWS = 8;
    /** 单个灰度白名单最多条目数。 */
    public static final int MAX_CANARY_WHITELIST_ENTRIES = 10_000;
    /** 单个发布目标最多元数据选择条件数。 */
    public static final int MAX_METADATA_SELECTORS = 32;
    /** 请求体策略硬上限，单位字节；流式传输也必须在入口限制总上传量。 */
    public static final int MAX_REQUEST_BYTES = 1_073_741_824;
    /** 可聚合并转换的响应体硬上限，单位字节。 */
    public static final int MAX_RESPONSE_TRANSFORM_BYTES = 16_777_216;
    /** 下游连接超时硬上限。 */
    public static final Duration MAX_CONNECT_TIMEOUT = Duration.ofSeconds(30);
    /** 下游响应与熔断时间配置硬上限。 */
    public static final Duration MAX_RESPONSE_TIMEOUT = Duration.ofMinutes(5);
    /** 单次请求总尝试次数硬上限，包含首次调用。 */
    public static final int MAX_RETRY_ATTEMPTS = 3;
    /** 单次重试退避或抖动硬上限。 */
    public static final Duration MAX_RETRY_BACKOFF = Duration.ofSeconds(5);
    /** 一次请求全部重试共享的总预算硬上限。 */
    public static final Duration MAX_RETRY_TOTAL_BUDGET = Duration.ofSeconds(30);
    /** 熔断统计滑动窗口最大样本数。 */
    public static final int MAX_CIRCUIT_SLIDING_WINDOW = 1_000;
    /** 每秒令牌补充速率硬上限。 */
    public static final double MAX_TOKEN_REPLENISH_RATE = 1_000_000d;
    /** 令牌桶容量、单次成本和窗口配额硬上限。 */
    public static final long MAX_TOKEN_OR_QUOTA = 1_000_000_000L;
    /** 配额统计窗口硬上限。 */
    public static final Duration MAX_QUOTA_WINDOW = Duration.ofDays(7);
    /** 单实例并发许可数硬上限。 */
    public static final int MAX_LOCAL_CONCURRENT = 100_000;
    /** 非阻塞并发许可等待时间硬上限。 */
    public static final Duration MAX_LOCAL_WAIT = Duration.ofSeconds(30);
    /** 单实例等待队列硬上限。 */
    public static final int MAX_LOCAL_QUEUE = 100_000;

    /** 常量容器不允许实例化。 */
    private DomainLimits() {}
}
