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

}
