package com.damai.gateway.application.port.out;

import com.damai.gateway.domain.access.SecretReference;

import java.util.concurrent.CompletionStage;

/**
 * 敏感材料解析端口；领域和应用只传递引用，调用方必须在使用完成后销毁返回材料。
 */
public interface SecretProvider {

    /**
     * 异步解析指定引用。
     *
     * @param reference 外部管理的敏感材料引用，不是材料本身
     * @return 短生命周期材料；不存在或解析失败时通过异常完成，使用方负责 {@link SecretMaterial#close()}
     */
    CompletionStage<SecretMaterial> resolve(SecretReference reference);
}
