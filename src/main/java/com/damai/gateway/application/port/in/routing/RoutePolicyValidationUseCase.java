package com.damai.gateway.application.port.in.routing;

/**
 * 路由策略校验入站用例；接收尚未构造领域包的原始候选文档，不激活策略或访问具体配置中心。
 */
public interface RoutePolicyValidationUseCase {

    /**
     * 同步执行一次策略校验。
     *
     * @param command 原始候选文档校验命令
     * @return 稳定排序的全部 schema/语义违规项；尚未能读取的版本和校验和为空
     */
    ValidationResult validate(ValidateRoutePolicyCommand command);

    /**
     * 执行与公开校验相同的完整管线并签发 PUBLISH 专用可信文档。
     *
     * @param command 原始候选文档校验命令
     * @return 同时保留精确 raw JSON、不可变 bundle 和已验证元数据的可信文档
     * @throws RoutePolicyValidationException 文档存在任一 schema、语义或 checksum 违规
     */
    ValidatedRoutePolicyDocument validateForActivation(ValidateRoutePolicyCommand command);
}
