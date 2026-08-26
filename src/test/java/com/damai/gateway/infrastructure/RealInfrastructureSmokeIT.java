package com.damai.gateway.infrastructure;

import com.alibaba.nacos.api.NacosFactory;
import com.alibaba.nacos.api.PropertyKeyConst;
import com.alibaba.nacos.api.naming.NamingService;
import com.damai.gateway.bootstrap.GatewayApplication;
import io.lettuce.core.RedisClient;
import io.lettuce.core.RedisURI;
import io.lettuce.core.api.StatefulRedisConnection;
import org.apache.kafka.clients.admin.AdminClient;
import org.apache.kafka.clients.admin.AdminClientConfig;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.env.Environment;
import org.springframework.test.context.ActiveProfiles;

import java.net.InetSocketAddress;
import java.net.Socket;
import java.time.Duration;
import java.util.Collection;
import java.util.Properties;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

@ActiveProfiles("real-infra")
@SpringBootTest(
        classes = GatewayApplication.class,
        properties = "spring.cloud.nacos.discovery.register-enabled=false",
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class RealInfrastructureSmokeIT {

    @Autowired
    private Environment environment;

    @Test
    @Timeout(20)
    void nacosIsReachable() throws Exception {
        Properties properties = new Properties();
        properties.setProperty(PropertyKeyConst.SERVER_ADDR,
                requiredProperty("spring.cloud.nacos.discovery.server-addr"));
        putIfPresent(properties, PropertyKeyConst.USERNAME,
                environment.getProperty("spring.cloud.nacos.username"));
        putIfPresent(properties, PropertyKeyConst.PASSWORD,
                environment.getProperty("spring.cloud.nacos.password"));

        NamingService namingService = NacosFactory.createNamingService(properties);
        try {
            assertThat(namingService.getServerStatus()).isEqualTo("UP");
        } finally {
            namingService.shutDown();
        }
    }

    @Test
    @Timeout(20)
    void redisSupportsTemporaryKeyLifecycle() {
        String host = requiredProperty("spring.data.redis.host");
        int port = environment.getProperty("spring.data.redis.port", Integer.class, 6379);
        String username = environment.getProperty("spring.data.redis.username");
        String password = environment.getProperty("spring.data.redis.password");

        RedisURI.Builder uriBuilder = RedisURI.builder()
                .withHost(host)
                .withPort(port)
                .withDatabase(environment.getProperty("spring.data.redis.database", Integer.class, 0))
                .withTimeout(Duration.ofSeconds(5));
        if (password != null && !password.isBlank()) {
            if (username != null && !username.isBlank()) {
                uriBuilder.withAuthentication(username, password);
            } else {
                uriBuilder.withPassword(password.toCharArray());
            }
        }

        String key = "damai:gateway:smoke:" + UUID.randomUUID();
        String value = UUID.randomUUID().toString();
        RedisClient client = RedisClient.create(uriBuilder.build());
        try (StatefulRedisConnection<String, String> connection = client.connect()) {
            connection.sync().set(key, value);
            assertThat(connection.sync().get(key)).isEqualTo(value);
            assertThat(connection.sync().del(key)).isEqualTo(1L);
            assertThat(connection.sync().get(key)).isNull();
        } finally {
            client.shutdown();
        }
    }

    @Test
    @Timeout(20)
    void kafkaDescribeClusterSucceedsWhenBrokerIsAvailable() throws Exception {
        String bootstrapServers = requiredProperty("spring.kafka.bootstrap-servers");
        assertThat(isFirstBrokerReachable(bootstrapServers))
                .as("Kafka bootstrap server must accept a TCP connection: %s", bootstrapServers)
                .isTrue();

        Properties properties = new Properties();
        properties.put(AdminClientConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers);
        properties.put(AdminClientConfig.REQUEST_TIMEOUT_MS_CONFIG, "5000");
        properties.put(AdminClientConfig.DEFAULT_API_TIMEOUT_MS_CONFIG, "10000");
        try (AdminClient adminClient = AdminClient.create(properties)) {
            String clusterId = adminClient.describeCluster().clusterId().get(10, TimeUnit.SECONDS);
            Collection<?> nodes = adminClient.describeCluster().nodes().get(10, TimeUnit.SECONDS);
            assertThat(clusterId).isNotBlank();
            assertThat(nodes).isNotEmpty();
        }
    }

    private static boolean isFirstBrokerReachable(String bootstrapServers) {
        String firstBroker = bootstrapServers.split(",", 2)[0].trim();
        int separator = firstBroker.lastIndexOf(':');
        if (separator < 1) {
            return false;
        }
        String host = firstBroker.substring(0, separator);
        int port = Integer.parseInt(firstBroker.substring(separator + 1));
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(host, port), 1000);
            return true;
        } catch (Exception ignored) {
            return false;
        }
    }

    private String requiredProperty(String name) {
        return environment.getRequiredProperty(name);
    }

    private static void putIfPresent(Properties properties, String key, String value) {
        if (value != null && !value.isBlank()) {
            properties.setProperty(key, value);
        }
    }
}
