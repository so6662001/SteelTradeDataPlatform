package com.sdp.app.biz.masterchange;

import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.masterdata.change.DictType;
import com.sdp.masterdata.change.DictVersions;
import com.sdp.masterdata.change.MasterChangeAudience;
import com.sdp.masterdata.change.MasterChangeScheduler;
import com.sdp.testsupport.env.SdpIntegrationTest;
import com.sdp.testsupport.env.SdpTestEnvInitializer;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.test.context.ContextConfiguration;

/**
 * 主数据变更流程在业务后台里怎么接的（默认配置，什么开关都不动）：受影响的厂家和下游问的是厂家资格认证和上架画像，
 * 不是放在内存里的空名单；到期生效的任务是开着的；字典版本号读得到。连真的 TiDB，只读。
 * 启动方式和冒烟测试一样，共用一个已经起好的应用。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "springdoc.api-docs.enabled=true")
@ContextConfiguration(initializers = SdpTestEnvInitializer.class)
@SdpIntegrationTest
class MasterChangeAudienceWiringTest {

    @Autowired
    private ApplicationContext context;

    @Test
    void 受众问的是企业模块_只有这一个实现() {
        assertThat(context.getBeansOfType(MasterChangeAudience.class)).hasSize(1);
        assertThat(context.getBean(MasterChangeAudience.class)).isInstanceOf(QualificationMasterChangeAudience.class);
    }

    @Test
    void 没有人有资格_没有人申报的大类_名单是空的() {
        MasterChangeAudience audience = context.getBean(MasterChangeAudience.class);
        assertThat(audience.millsQualifiedFor(List.of("IT_T_M1_05_NOBODY"))).isEmpty();
        List<List<Long>> batches = new ArrayList<>();
        audience.forEachDownstreamDeclaring(List.of("IT_T_M1_05_NOBODY"), 200, batches::add);
        assertThat(batches).isEmpty();
    }

    @Test
    void 到期生效的任务开着_九种字典的版本号都读得到() {
        assertThat(context.getBean(MasterChangeScheduler.class).isRunning()).isTrue();
        DictVersions versions = context.getBean(DictVersions.class);
        assertThat(versions.all()).containsOnlyKeys(DictType.values());
        assertThat(versions.current(DictType.CATEGORY).label()).matches("\\d{4}\\.\\d{2}\\.\\d{2}");
    }
}
