package com.sdp.app.biz.material;

import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.masterdata.mill.BrandDictionary;
import com.sdp.masterdata.mill.BrandOwnerNameLookup;
import com.sdp.masterdata.mill.QualifiedCategoryLookup;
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
 * 生产厂家与品牌要问企业模块的两件事在业务后台里怎么接的（默认配置，什么开关都不动）：企业的资格大类问的是厂家资格认证，
 * 不是放在内存里的空清单；品牌归属企业的名称问的是企业档案。连真的 TiDB，只读：厂家资格的正式表、企业档案的种子（9200001）。
 * 启动方式和冒烟测试一样，共用一个已经起好的应用。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "springdoc.api-docs.enabled=true")
@ContextConfiguration(initializers = SdpTestEnvInitializer.class)
@SdpIntegrationTest
class MaterialLookupWiringTest {

    /** O 线的标识段里没有用过的一家：企业档案和厂家资格里都没有它。 */
    private static final long NOBODY = 9_595_998L;

    @Autowired
    private ApplicationContext context;

    @Test
    void 资格大类问的是厂家资格认证_只有这一个实现() {
        assertThat(context.getBeansOfType(QualifiedCategoryLookup.class)).hasSize(1);
        assertThat(context.getBean(QualifiedCategoryLookup.class)).isInstanceOf(QualificationScopeCategoryLookup.class);
    }

    @Test
    void 没有厂家资格的企业_资格大类是空的_也就没有本厂品牌() {
        assertThat(context.getBean(QualifiedCategoryLookup.class).qualifiedCategoryCodes(NOBODY)).isEmpty();
        assertThat(context.getBean(BrandDictionary.class).ownBrandIds(List.of(NOBODY), "CONSTRUCTION_STEEL")).isEmpty();
    }

    @Test
    void 品牌归属企业的名称问的是企业档案_没有档案的不在结果里() {
        assertThat(context.getBeansOfType(BrandOwnerNameLookup.class)).hasSize(1);

        Map<Long, String> names = context.getBean(BrandOwnerNameLookup.class).namesOf(List.of(9_200_001L, NOBODY));

        assertThat(names).containsOnlyKeys(9_200_001L);
        assertThat(names.get(9_200_001L)).isEqualTo("虚构甲钢铁有限公司");
    }
}
