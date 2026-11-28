package com.sdp.app.upstream;

import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.testsupport.env.SdpIntegrationTest;
import com.sdp.testsupport.env.SdpTestEnvInitializer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.ContextConfiguration;

/**
 * 分析库连不上、交易库正常时：就绪检查仍然正常（看板读的是交易库里的预计算结果，不该跟着不可用），
 * 总的健康状态报“不正常”，不带细节。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "SDP_STARROCKS_ADDRESS=127.0.0.1:1",
        "sdp.datasource.fact.connection-timeout=1s"})
@ContextConfiguration(initializers = SdpTestEnvInitializer.class)
@SdpIntegrationTest
class UpstreamApiFactDownTest {

    @Autowired
    private TestRestTemplate rest;

    @Test
    void 就绪检查只看交易库_仍然正常() {
        ResponseEntity<String> response = rest.getForEntity("/actuator/health/readiness", String.class);
        assertThat(response.getStatusCode().value()).isEqualTo(200);
        assertThat(response.getBody()).isEqualTo("{\"status\":\"UP\"}");
    }

    @Test
    void 总的健康状态不正常_不暴露细节() {
        ResponseEntity<String> response = rest.getForEntity("/actuator/health", String.class);
        assertThat(response.getStatusCode().value()).isEqualTo(503);
        assertThat(response.getBody()).contains("\"status\":\"DOWN\"")
                .doesNotContain("components").doesNotContain("127.0.0.1").doesNotContain("sdp_fact");
    }
}
