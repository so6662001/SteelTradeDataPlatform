package com.sdp.common.web;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import jakarta.servlet.Filter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.ResponseEntity;

/**
 * 起一个真的服务，检查没有经过控制器就出错的请求（在过滤器里被拒绝、过滤器里抛异常）也是统一结构。
 */
@SpringBootTest(classes = TestApp.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(ErrorDispatchTest.Filters.class)
class ErrorDispatchTest {

    @TestConfiguration
    static class Filters {
        @Bean
        Filter rejectingFilter() {
            return (request, response, chain) -> {
                String uri = ((HttpServletRequest) request).getRequestURI();
                if (uri.startsWith("/f/denied")) {
                    ((HttpServletResponse) response).sendError(403, "内部原因：账号 sdp_upstream 无权访问 sdp_detail");
                } else if (uri.startsWith("/f/boom")) {
                    throw new IllegalStateException("过滤器里的内部细节 secret-detail");
                } else {
                    chain.doFilter(request, response);
                }
            };
        }
    }

    @Autowired
    private TestRestTemplate rest;

    @Test
    void 在过滤器里被拒绝_返回统一结构_不带内部原因() {
        ResponseEntity<JsonNode> response = rest.getForEntity("/f/denied", JsonNode.class);
        assertThat(response.getStatusCode().value()).isEqualTo(403);
        JsonNode body = response.getBody();
        assertThat(body.get("code").asInt()).isEqualTo(1102);
        assertThat(body.get("message").asText()).isEqualTo("没有权限执行这个操作");
        assertThat(body.get("data").isNull()).isTrue();
        assertThat(body.toString()).doesNotContain("sdp_detail").doesNotContain("sdp_upstream");
        String header = response.getHeaders().getFirst(RequestIdFilter.HEADER);
        assertThat(header).matches("req-[0-9a-f]{16}");
        assertThat(body.get("requestId").asText()).isEqualTo(header);
    }

    @Test
    void 过滤器里抛异常_返回5001_不带内部细节() {
        ResponseEntity<JsonNode> response = rest.getForEntity("/f/boom", JsonNode.class);
        assertThat(response.getStatusCode().value()).isEqualTo(500);
        JsonNode body = response.getBody();
        assertThat(body.get("code").asInt()).isEqualTo(5001);
        assertThat(body.get("message").asText()).isEqualTo("平台内部错误");
        assertThat(body.toString()).doesNotContain("secret-detail").doesNotContain("IllegalStateException")
                .doesNotContain("trace");
        assertThat(body.size()).isEqualTo(4);
        String header = response.getHeaders().getFirst(RequestIdFilter.HEADER);
        assertThat(body.get("requestId").asText()).isEqualTo(header);
    }

    @Test
    void 真的服务上地址不存在也是统一结构() {
        ResponseEntity<JsonNode> response = rest.getForEntity("/no-such-path", JsonNode.class);
        assertThat(response.getStatusCode().value()).isEqualTo(404);
        assertThat(response.getBody().get("code").asInt()).isEqualTo(2101);
        assertThat(response.getBody().get("requestId").asText())
                .isEqualTo(response.getHeaders().getFirst(RequestIdFilter.HEADER));
    }

    @Test
    void 默认配置_接口文档关闭_管理端点只开健康检查() {
        assertThat(rest.getForEntity("/v3/api-docs", JsonNode.class).getStatusCode().value()).isEqualTo(404);
        assertThat(rest.getForEntity("/actuator/env", JsonNode.class).getStatusCode().value()).isEqualTo(404);
    }
}
