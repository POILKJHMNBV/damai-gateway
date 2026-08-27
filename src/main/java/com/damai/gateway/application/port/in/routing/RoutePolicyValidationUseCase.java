package com.damai.gateway.application.port.in.routing;

/**
 * 路由策略校验入站用例；只校验内存中的策略包，不激活策略或访问具体配置中心。
 */
public interface RoutePolicyValidationUseCase {

    /**
     * 同步执行一次策略校验。
     *
     * @param command 只校验命令
     * @return 与策略版本绑定的校验结果
     */
    ValidationResult validate(ValidateRoutePolicyCommand command);
}
