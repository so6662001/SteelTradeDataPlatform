package com.sdp.app.downstream.admission;

import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.enterprise.admission.AcceptedCategoryLookup;
import com.sdp.enterprise.admission.AdmissionApplicationService;
import com.sdp.enterprise.admission.AgreementService;
import com.sdp.enterprise.admission.CategoryAcceptance;
import com.sdp.enterprise.admission.OnboardingProgressService;
import com.sdp.enterprise.status.SectorStatusRedispatcher;
import com.sdp.testsupport.env.SdpIntegrationTest;
import com.sdp.testsupport.env.SdpTestEnvInitializer;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.test.context.ContextConfiguration;

/**
 * 企业模块在下游服务里怎么接的：这个应用只用企业自己办的那部分（准入申请、协议确认、入驻进度）。
 * 板块状态变更事件的补发只在业务后台做——这个应用的数据库账号读不了事件表，application.yml 里把补发关了。
 * 启动方式和冒烟测试一样，共用一个已经起好的应用。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "springdoc.api-docs.enabled=true")
@ContextConfiguration(initializers = SdpTestEnvInitializer.class)
@SdpIntegrationTest
class DownstreamAdmissionWiringTest {

    @Autowired
    private ApplicationContext context;

    @Test
    void 企业自己办的三个服务和大类清单都在() {
        assertThat(context.getBeansOfType(AdmissionApplicationService.class)).hasSize(1);
        assertThat(context.getBeansOfType(AgreementService.class)).hasSize(1);
        assertThat(context.getBeansOfType(OnboardingProgressService.class)).hasSize(1);
        assertThat(context.getBeansOfType(AcceptedCategoryLookup.class)).hasSize(1);
    }

    @Test
    void 大类清单问的是品类树_这个应用的数据库账号读得到() {
        AcceptedCategoryLookup categories = context.getBean(AcceptedCategoryLookup.class);

        assertThat(categories).isInstanceOf(CategoryDirectoryAcceptedLookup.class);
        assertThat(categories.declarable()).extracting(CategoryAcceptance::categoryCode).contains("CONSTRUCTION_STEEL",
                "HOT_ROLLED_COIL", "MEDIUM_PLATE", "COLD_ROLLED_COATED", "PIPE", "SECTION_STEEL", "SPECIAL_STEEL",
                "STAINLESS_STEEL", "AUX_MATERIAL");
        assertThat(categories.lookup(List.of("AUX_MATERIAL", "NS_CEMENT")).get("NS_CEMENT"))
                .isEqualTo(CategoryAcceptance.unknown("NS_CEMENT"));
    }

    @Test
    void 板块状态变更事件的补发没有在跑() {
        assertThat(context.getEnvironment().getProperty("sdp.enterprise.status-event.redispatch-interval"))
                .isEqualTo("0");
        assertThat(context.getBeansOfType(SectorStatusRedispatcher.class).values())
                .allSatisfy(redispatcher -> assertThat(redispatcher.isRunning()).isFalse());
    }
}
