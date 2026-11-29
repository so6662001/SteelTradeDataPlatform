package com.sdp.testsupport.web;

import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.testsupport.env.SdpIntegrationTest;
import com.sdp.testsupport.env.SdpTestEnvInitializer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.test.context.ContextConfiguration;

/**
 * 每个应用继承一次：除了没有默认值、必须给的几项（数据库的地址和密码；有页面接口的应用还有身份端口用哪种实现），
 * 不加任何额外配置把应用起起来，检查默认配置是安全的。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ContextConfiguration(initializers = SdpTestEnvInitializer.class)
@SdpIntegrationTest
public abstract class AbstractAppDefaultConfigTest {

    @Autowired
    private TestRestTemplate rest;

    @Test
    void 默认不输出接口文档() {
        assertThat(rest.getForEntity("/v3/api-docs", String.class).getStatusCode().value()).isEqualTo(404);
        assertThat(rest.getForEntity("/swagger-ui.html", String.class).getStatusCode().value()).isEqualTo(404);
        assertThat(rest.getForEntity("/swagger-ui/index.html", String.class).getStatusCode().value()).isEqualTo(404);
    }
}
