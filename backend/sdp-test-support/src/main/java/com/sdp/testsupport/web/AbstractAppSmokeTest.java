package com.sdp.testsupport.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.JsonNode;
import com.sdp.testsupport.env.SdpIntegrationTest;
import com.sdp.testsupport.env.SdpTestEnvInitializer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.http.ResponseEntity;

/**
 * 每个应用继承一次：把应用真的起起来（随机端口），用它自己的账号连测试环境的数据库，
 * 检查它能启动、健康检查正常、接口文档能输出、出错的响应是统一结构。子类要放在应用的根包下。
 *
 * <p>要先运行 deploy/env.sh up。测试环境没起来时这些测试失败，不跳过。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "springdoc.api-docs.enabled=true")
@ContextConfiguration(initializers = SdpTestEnvInitializer.class)
@SdpIntegrationTest
public abstract class AbstractAppSmokeTest {

    private static final String REQUEST_ID_HEADER = "X-Request-Id";
    private static final String REQUEST_ID_PATTERN = "req-[0-9a-f]{16}";

    @Autowired
    private TestRestTemplate rest;

    @Value("${spring.application.name}")
    private String applicationName;

    @Value("${spring.flyway.enabled}")
    private String flywayEnabled;

    private final String expectedApplicationName;

    protected AbstractAppSmokeTest(String expectedApplicationName) {
        this.expectedApplicationName = expectedApplicationName;
    }

    @Test
    void 应用名配置正确() {
        assertThat(applicationName).isEqualTo(expectedApplicationName);
    }

    @Test
    void 健康检查正常_不暴露细节() {
        ResponseEntity<JsonNode> response = rest.getForEntity("/actuator/health", JsonNode.class);
        assertThat(response.getStatusCode().value()).isEqualTo(200);
        assertThat(response.getBody().get("status").asText()).isEqualTo("UP");
        assertThat(response.getBody().has("components")).isFalse();
    }

    @Test
    void 就绪检查把数据库算进去_数据库连得上时是正常() {
        ResponseEntity<JsonNode> response = rest.getForEntity("/actuator/health/readiness", JsonNode.class);
        assertThat(response.getStatusCode().value()).isEqualTo(200);
        assertThat(response.getBody().get("status").asText()).isEqualTo("UP");
        assertThat(response.getBody().has("components")).isFalse();
    }

    @Test
    void 应用的类路径上没有迁移工具_启动时不跑迁移() {
        // 迁移只由部署步骤里的 deploy/migrate.sh 执行（OQ-007），应用里连 Flyway 都不带
        assertThatThrownBy(() -> Class.forName("org.flywaydb.core.Flyway")).isInstanceOf(ClassNotFoundException.class);
        assertThat(flywayEnabled).isEqualTo("false");
    }

    @Test
    void 健康检查以外的管理端点不开放() {
        for (String endpoint : new String[] {"env", "beans", "configprops", "heapdump", "mappings", "loggers"}) {
            assertThat(rest.getForEntity("/actuator/" + endpoint, String.class).getStatusCode().value())
                    .as("/actuator/%s", endpoint).isEqualTo(404);
        }
    }

    @Test
    void 接口文档能输出_标题是应用名() {
        ResponseEntity<JsonNode> response = rest.getForEntity("/v3/api-docs", JsonNode.class);
        assertThat(response.getStatusCode().value()).isEqualTo(200);
        JsonNode body = response.getBody();
        assertThat(body.get("openapi").asText()).startsWith("3.");
        assertThat(body.get("info").get("title").asText()).isEqualTo(expectedApplicationName);
        assertThat(body.path("paths").has("/error")).as("框架内部的错误地址不进接口文档").isFalse();
    }

    @Test
    void 地址不存在时返回统一结构并带请求追踪号() {
        ResponseEntity<JsonNode> response = rest.getForEntity("/no-such-path", JsonNode.class);
        assertThat(response.getStatusCode().value()).isEqualTo(404);
        JsonNode body = response.getBody();
        assertThat(body.size()).isEqualTo(4);
        assertThat(body.get("code").asInt()).isEqualTo(2101);
        assertThat(body.get("message").asText()).isNotBlank();
        assertThat(body.get("data").isNull()).isTrue();
        String header = response.getHeaders().getFirst(REQUEST_ID_HEADER);
        assertThat(header).matches(REQUEST_ID_PATTERN);
        assertThat(body.get("requestId").asText()).isEqualTo(header);
    }
}
