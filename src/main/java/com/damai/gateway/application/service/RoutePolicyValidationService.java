package com.damai.gateway.application.service;

/**
 * 路由策略校验服务边界；只返回结果，不激活策略、不访问具体配置中心。
 */
public interface RoutePolicyValidationService {

    /**
     * 同步执行内存中的策略校验。
     *
     * @param command 只校验命令
     * @return 与策略版本绑定的校验结果
     */
    ValidationResult validate(ValidateRoutePolicyCommand command);
}
