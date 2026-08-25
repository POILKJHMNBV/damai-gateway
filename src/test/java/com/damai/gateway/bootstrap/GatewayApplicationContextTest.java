package com.damai.gateway.bootstrap;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.test.context.ActiveProfiles;

import static org.assertj.core.api.Assertions.assertThat;

@ActiveProfiles("local")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class GatewayApplicationContextTest {

    @Autowired
    private ApplicationContext applicationContext;

    @Test
    void startsWithoutExternalInfrastructure() {
        assertThat(applicationContext.getBean(GatewayApplication.class)).isNotNull();
    }
}
