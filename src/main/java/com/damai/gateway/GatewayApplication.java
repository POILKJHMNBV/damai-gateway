package com.damai.gateway;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cloud.client.discovery.EnableDiscoveryClient;

@SpringBootApplication
@EnableDiscoveryClient
public class GatewayApplication {
    public static void main(String[] args) {
        System.setProperty("nacos.logging.default.config.enabled","false");
        System.setProperty("dubbo.meta.cache.filePath","./dubbo");
        System.setProperty("dubbo.mapping.cache.filePath","./dubbo");
        SpringApplication.run(GatewayApplication.class, args);
    }
}
