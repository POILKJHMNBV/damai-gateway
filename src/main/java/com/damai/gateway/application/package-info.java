/**
 * 应用层；通过入站用例编排领域策略，并通过出站端口隔离外部系统。
 *
 * <p>入站契约按业务能力位于 {@code application.port.in}，具体应用服务预留在
 * {@code application.service}，避免把命令、查询和结果模型误当作服务实现。</p>
 */
package com.damai.gateway.application;
