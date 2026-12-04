package com.sdp.app.biz.access;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.sdp.app.biz.BizApiApplication;
import com.sdp.common.params.PlatformParams;
import com.sdp.common.params.PublishedDisclosureParams;
import com.sdp.testsupport.audit.InMemoryAuditConfig;
import com.sdp.testsupport.env.SdpIntegrationTest;
import com.sdp.testsupport.env.SdpTestEnvInitializer;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ContextConfiguration;

/**
 * 已向下游公示的披露门槛的当前值（需求 DN-52；业务方 2026-12-04 修订 OQ-466）：运营后台里登录的人都能读，
 * 只有公示清单里的四项、只有当前值；没登录 1101，企业端的人 1102。读的是环境共用的平台参数，不改任何数据。
 */
@SpringBootTest(classes = BizApiApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ContextConfiguration(initializers = SdpTestEnvInitializer.class)
@SdpIntegrationTest
@Import(InMemoryAuditConfig.class)
class DisclosureNoticeApiTest {

    private static final String NOTICE = "/api/biz/disclosure-notice";
    private static final List<String> PLATFORM_ACCOUNTS = List.of("op_master", "op_quality", "op_finance",
            "op_operator", "op_auditor", "op_super", "op_conflict");

    @LocalServerPort
    private int port;

    private AdminAccessHttpClient client;

    @BeforeEach
    void setUp() {
        client = new AdminAccessHttpClient(port);
    }

    @Test
    void 公示清单就是DN52写明的四项_次序照公示页() {
        assertThat(PublishedDisclosureParams.all()).containsExactly(PlatformParams.DISCLOSURE_K,
                PlatformParams.DISCLOSURE_DOMINANCE_1, PlatformParams.DISCLOSURE_DOMINANCE_2,
                PlatformParams.DISCLOSURE_N_MIN);
        assertThat(PublishedDisclosureParams.isPublished("price.kPrice")).isFalse();
        assertThat(PublishedDisclosureParams.isPublished("disclosure.minBackfillBatch")).isFalse();
    }

    @Test
    void 运营后台里登录的人都读得到_包括没有防反推参数权限的和互斥账号_内容只有四项的当前值() {
        for (String account : PLATFORM_ACCOUNTS) {
            JsonNode data = client.get(account, NOTICE).ok();
            assertThat(AdminAccessHttpClient.fieldNames(data)).as(account).containsExactly("items");
            List<String> codes = new ArrayList<>();
            data.get("items").forEach(item -> codes.add(item.get("code").asText()));
            assertThat(codes).as(account).containsExactly("disclosure.k", "disclosure.dominance1",
                    "disclosure.dominance2", "disclosure.nMin");
            for (JsonNode item : data.get("items")) {
                assertThat(AdminAccessHttpClient.fieldNames(item)).as(account + " " + item)
                        .isSubsetOf("code", "name", "value", "valueLabel", "unit", "effectiveFrom")
                        .contains("code", "name", "value", "valueLabel");
                assertThat(item.get("value").asText()).as(account + " " + item).matches("\\d+");
                assertThat(item.get("valueLabel").asText()).as(account + " " + item).startsWith(item.get("value").asText());
            }
            /* 参数页才有的内容不经这里出去 */
            assertThat(data.toString()).doesNotContain("inFlight").doesNotContain("defaultValue")
                    .doesNotContain("canSubmit").doesNotContain("versionNo").doesNotContain("min\"");
        }
    }

    @Test
    void 没登录1101_企业端的人1102() {
        client.get(null, NOTICE).denied(401, 1101);
        client.get("up_admin", NOTICE).denied(403, 1102);
        client.get("dn_admin", NOTICE).denied(403, 1102);
    }
}
