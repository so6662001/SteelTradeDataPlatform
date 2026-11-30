package com.sdp.app.biz.admission;

import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.enterprise.admission.AcceptedCategoryLookup;
import com.sdp.enterprise.admission.CategoryAcceptance;
import com.sdp.testsupport.env.SdpIntegrationTest;
import com.sdp.testsupport.env.SdpTestEnvInitializer;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.test.context.ContextConfiguration;

/**
 * 准入的受理范围在业务后台里怎么接的（默认配置，什么开关都不动）：问的是品类树，不是照原型抄的固定清单；
 * 受理范围扩大的监听器在。连真的 TiDB，只读品类树的正式表（初始数据 V78 的九个大类）。
 * 启动方式和冒烟测试一样，共用一个已经起好的应用。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "springdoc.api-docs.enabled=true")
@ContextConfiguration(initializers = SdpTestEnvInitializer.class)
@SdpIntegrationTest
class AdmissionCategoryWiringTest {

    @Autowired
    private ApplicationContext context;

    @Test
    void 受理范围问的是品类树_监听器在() {
        assertThat(context.getBeansOfType(AcceptedCategoryLookup.class)).hasSize(1);
        assertThat(context.getBean(AcceptedCategoryLookup.class)).isInstanceOf(CategoryDirectoryAcceptedLookup.class);
        assertThat(context.getBeansOfType(AdmissionScopeOpenedListener.class)).hasSize(1);
    }

    @Test
    void 能申报的大类是品类树里启用的大类_初始数据的九个都在而且都受理() {
        List<CategoryAcceptance> declarable = context.getBean(AcceptedCategoryLookup.class).declarable();

        assertThat(declarable).extracting(CategoryAcceptance::categoryCode).contains("CONSTRUCTION_STEEL",
                "HOT_ROLLED_COIL", "MEDIUM_PLATE", "COLD_ROLLED_COATED", "PIPE", "SECTION_STEEL", "SPECIAL_STEEL",
                "STAINLESS_STEEL", "AUX_MATERIAL");
        assertThat(declarable).allSatisfy(category -> assertThat(category.declarable()).isTrue());
        assertThat(declarable).filteredOn(category -> category.categoryCode().equals("AUX_MATERIAL"))
                .singleElement().satisfies(category -> {
                    assertThat(category.name()).isEqualTo("配套辅材");
                    assertThat(category.steel()).isFalse();
                    assertThat(category.accepted()).isTrue();
                });
    }

    @Test
    void 按编码查_品类树里没有的编码是不存在() {
        Map<String, CategoryAcceptance> found = context.getBean(AcceptedCategoryLookup.class)
                .lookup(List.of("CONSTRUCTION_STEEL", "NS_CEMENT"));

        assertThat(found.get("CONSTRUCTION_STEEL").accepted()).isTrue();
        assertThat(found.get("CONSTRUCTION_STEEL").steel()).isTrue();
        assertThat(found.get("NS_CEMENT")).isEqualTo(CategoryAcceptance.unknown("NS_CEMENT"));
    }
}
