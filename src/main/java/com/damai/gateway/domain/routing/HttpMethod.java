package com.damai.gateway.domain.routing;

/** 策略使用的 HTTP 方法名称，避免领域层依赖任何 HTTP 框架类型。 */
public enum HttpMethod {
    /** 建立隧道连接。 */
    CONNECT,
    /** 删除资源。 */
    DELETE,
    /** 获取资源。 */
    GET,
    /** 仅获取响应头。 */
    HEAD,
    /** 查询通信选项。 */
    OPTIONS,
    /** 部分更新资源。 */
    PATCH,
    /** 提交或创建资源。 */
    POST,
    /** 整体创建或替换资源。 */
    PUT,
    /** 回显诊断请求；通常应在边界层禁用。 */
    TRACE
}
