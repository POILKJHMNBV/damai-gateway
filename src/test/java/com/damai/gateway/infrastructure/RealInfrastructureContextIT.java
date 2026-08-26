package com.damai.gateway.infrastructure;

import com.alibaba.cloud.nacos.NacosConfigProperties;
import com.alibaba.cloud.nacos.NacosDiscoveryProperties;
import com.damai.gateway.bootstrap.GatewayApplication;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.actuate.health.HealthEndpoint;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.cloud.gateway.config.GatewayProperties;
import org.springframework.context.ApplicationContext;
import org.springframework.data.redis.connection.ReactiveRedisConnectionFactory;
import org.springframework.test.context.ActiveProfiles;

import static org.assertj.core.api.Assertions.assertThat;

@ActiveProfiles("real-infra")
@SpringBootTest(
        classes = GatewayApplication.class,
        properties = "spring.cloud.nacos.discovery.register-enabled=false",
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class RealInfrastructureContextIT {

    @Autowired
    private ApplicationContext applicationContext;

    @Test
    void gatewayNacosReactiveRedisAndActuatorShareOneContext() {
        assertThat(applicationContext.getBeansOfType(GatewayProperties.class)).isNotEmpty();
        assertThat(applicationContext.getBeansOfType(NacosDiscoveryProperties.class)).isNotEmpty();
        assertThat(applicationContext.getBeansOfType(NacosConfigProperties.class)).isNotEmpty();
        assertThat(applicationContext.getBeansOfType(ReactiveRedisConnectionFactory.class)).isNotEmpty();
        assertThat(applicationContext.getBeansOfType(HealthEndpoint.class)).isNotEmpty();

        GatewayProperties gatewayProperties = applicationContext.getBean(GatewayProperties.class);
        assertThat(gatewayProperties.getRoutes()).isEmpty();
    }
}
