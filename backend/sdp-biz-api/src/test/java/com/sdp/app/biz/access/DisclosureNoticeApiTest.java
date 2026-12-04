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
 * 已向下游公示的披露参数的当前值（需求 DN-52，V0.28 修订；业务方 2026-12-04 13:46、14:39、14:55 UTC）：运营后台里登录的人都能读，
 * 只有公示清单里的十三项、只有当前值；没登录 1101，企业端的人 1102。读的是环境共用的平台参数，不改任何数据。
 */
@SpringBootTest(classes = BizApiApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ContextConfiguration(initializers = SdpTestEnvInitializer.class)
@SdpIntegrationTest
@Import(InMemoryAuditConfig.class)
class DisclosureNoticeApiTest {

    private static final String NOTICE = "/api/biz/disclosure-notice";
    private static final List<String> PLATFORM_ACCOUNTS = List.of("op_master", "op_quality", "op_finance",
            "op_operator", "op_auditor", "op_super", "op_conflict");
    /** 透明账本“披露规则公示”写出数值、业务方清单也列了的十三项，按账本的次序。 */
    private static final List<String> PUBLISHED_CODES = List.of("disclosure.nMin", "disclosure.k",
            "disclosure.dominance1", "disclosure.dominance2", "disclosure.minBackfillBatch", "price.kPrice",
            "price.dominance1", "price.dominance2", "price.otherBrandMinBrands", "price.otherBrandMaxShare",
            "price.rounding", "price.coverageBands", "price.finestTime");

    @LocalServerPort
    private int port;

    private AdminAccessHttpClient client;

    @BeforeEach
    void setUp() {
        client = new AdminAccessHttpClient(port);
    }

    @Test
    void 公示清单就是DN52修订后写明的十三项_次序照透明账本_没公示的不在里面() {
        assertThat(PublishedDisclosureParams.all()).containsExactly(PlatformParams.DISCLOSURE_N_MIN,
                PlatformParams.DISCLOSURE_K, PlatformParams.DISCLOSURE_DOMINANCE_1, PlatformParams.DISCLOSURE_DOMINANCE_2,
                PlatformParams.DISCLOSURE_MIN_BACKFILL_BATCH, PlatformParams.PRICE_K, PlatformParams.PRICE_DOMINANCE_1,
                PlatformParams.PRICE_DOMINANCE_2, PlatformParams.PRICE_OTHER_BRAND_MIN_BRANDS,
                PlatformParams.PRICE_OTHER_BRAND_MAX_SHARE, PlatformParams.PRICE_ROUNDING,
                PlatformParams.PRICE_COVERAGE_BANDS, PlatformParams.PRICE_FINEST_TIME);
        /* 透明账本上没有写的 */
        assertThat(PublishedDisclosureParams.isPublished("disclosure.minChangeBatch")).isFalse();
        assertThat(PublishedDisclosureParams.isPublished("disclosure.rollupMinStandalone")).isFalse();
        assertThat(PublishedDisclosureParams.isPublished("price.reviewCycleMonths")).isFalse();
        /* 透明账本上有、业务方清单没有逐项列到的，等 OQ-481 确认后才加 */
        assertThat(PublishedDisclosureParams.isPublished("disclosure.contributorBands")).isFalse();
        assertThat(PublishedDisclosureParams.isPublished("disclosure.tonnageRounding")).isFalse();
    }

    @Test
    void 运营后台里登录的人都读得到_包括没有防反推参数权限的和互斥账号_内容只有公示各项的当前值() {
        for (String account : PLATFORM_ACCOUNTS) {
            JsonNode data = client.get(account, NOTICE).ok();
            assertThat(AdminAccessHttpClient.fieldNames(data)).as(account).containsExactly("items");
            List<String> codes = new ArrayList<>();
            data.get("items").forEach(item -> codes.add(item.get("code").asText()));
            assertThat(codes).as(account).containsExactlyElementsOf(PUBLISHED_CODES);
            for (JsonNode item : data.get("items")) {
                assertThat(AdminAccessHttpClient.fieldNames(item)).as(account + " " + item)
                        .isSubsetOf("code", "name", "value", "valueLabel", "unit", "effectiveFrom")
                        .contains("code", "name", "value", "valueLabel");
                assertThat(item.get("value").asText()).as(account + " " + item).isNotBlank();
                assertThat(item.get("valueLabel").asText()).as(account + " " + item).isNotBlank();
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
