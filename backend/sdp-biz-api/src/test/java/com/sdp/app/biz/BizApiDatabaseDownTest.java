package com.sdp.app.biz;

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
 * 交易库连不上时：应用照样能起来，就绪检查报“不正常”（不带任何细节），存活检查仍然正常。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "SDP_TIDB_ADDRESS=127.0.0.1:1",
        "sdp.datasource.biz.connection-timeout=1s",
        "sdp.datasource.audit.connection-timeout=1s"})
@ContextConfiguration(initializers = SdpTestEnvInitializer.class)
@SdpIntegrationTest
class BizApiDatabaseDownTest {

    @Autowired
    private TestRestTemplate rest;

    @Test
    void 就绪检查不正常_不暴露地址账号和原因() {
        ResponseEntity<String> response = rest.getForEntity("/actuator/health/readiness", String.class);
        assertThat(response.getStatusCode().value()).isEqualTo(503);
        assertThat(response.getBody()).isEqualTo("{\"status\":\"DOWN\"}");
    }

    @Test
    void 总的健康状态不正常_不暴露细节() {
        ResponseEntity<String> response = rest.getForEntity("/actuator/health", String.class);
        assertThat(response.getStatusCode().value()).isEqualTo(503);
        assertThat(response.getBody()).contains("\"status\":\"DOWN\"")
                .doesNotContain("components").doesNotContain("127.0.0.1").doesNotContain("jdbc")
                .doesNotContain("sdp_biz").doesNotContain("Exception");
    }

    @Test
    void 存活检查仍然正常_数据库暂时连不上不该让实例被重启() {
        ResponseEntity<String> response = rest.getForEntity("/actuator/health/liveness", String.class);
        assertThat(response.getStatusCode().value()).isEqualTo(200);
        assertThat(response.getBody()).isEqualTo("{\"status\":\"UP\"}");
    }
}
