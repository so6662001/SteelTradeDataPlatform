package com.sdp.app.biz.qualification;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.sdp.app.biz.BizApiApplication;
import com.sdp.app.biz.session.ProvisionalUpstreamContextProvider;
import com.sdp.app.biz.session.UpstreamContextProvider;
import com.sdp.ports.identity.stub.StubSeedAccounts;
import com.sdp.ports.identity.stub.StubSeedAccounts.SeedAccount;
import com.sdp.testsupport.audit.InMemoryAuditConfig;
import com.sdp.testsupport.env.SdpIntegrationTest;
import com.sdp.testsupport.env.SdpTestEnvInitializer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ContextConfiguration;

/**
 * 会话里上游的资格状态默认读资格表（见 AdminQualificationApiTest、SessionApiTest）。这里看留给测试的另一条路：
 * 配成 {@code sdp.biz.session.qualification-source=provisional} 以后，用的还是身份替身按种子企业给的固定值，不读资格表。
 * 只读，不写任何表。
 */
@SpringBootTest(classes = BizApiApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "sdp.biz.session.qualification-source=provisional")
@ContextConfiguration(initializers = SdpTestEnvInitializer.class)
@SdpIntegrationTest
@Import(InMemoryAuditConfig.class)
class SessionQualificationSourceTest {

    @LocalServerPort
    private int port;

    @Autowired
    private UpstreamContextProvider provider;

    @Test
    void 配成替身以后_会话里上游的资格状态是替身给各家种子企业的固定值() {
        assertThat(provider).isInstanceOf(ProvisionalUpstreamContextProvider.class);

        QualificationApiClient client = new QualificationApiClient(port);
        for (String name : new String[] {"up_admin", "up2_admin", "up3_admin", "up4_admin", "up5_admin"}) {
            SeedAccount account = StubSeedAccounts.find(name).orElseThrow();
            JsonNode upstream = client.get(name, "/api/biz/session").ok().data().get("upstream");
            assertThat(upstream.get("qualStatus").asText()).as(name)
                    .isEqualTo(account.enterprise().upstreamProfile().qualStatus());
            assertThat(upstream.get("hasSteelQual").asBoolean()).as(name)
                    .isEqualTo(account.enterprise().upstreamProfile().hasSteelQual());
        }
    }
}
