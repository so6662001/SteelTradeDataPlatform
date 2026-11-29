package com.sdp.app.aggregator;

import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.common.params.EffectiveContentReader;
import com.sdp.common.params.ParamDefinition;
import com.sdp.common.params.ParamHistory;
import com.sdp.common.params.ParamReader;
import com.sdp.common.params.ParamSnapshot;
import com.sdp.common.params.PlatformParams;
import com.sdp.common.params.ReviewableChangeType;
import com.sdp.params.CachedParamReader;
import com.sdp.params.ChangeTypeRegistry;
import com.sdp.params.ParamActivationScheduler;
import com.sdp.params.ParamActivator;
import com.sdp.params.ParamBeans;
import com.sdp.params.ParamChangeService;
import com.sdp.params.ParamChangeStore;
import com.sdp.params.StoredEffectiveContentReader;
import com.sdp.testsupport.env.SdpIntegrationTest;
import com.sdp.testsupport.env.SdpTestEnvInitializer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.test.context.ContextConfiguration;

/**
 * 参数中心在聚合服务里怎么接的：聚合读此刻生效的平台参数（披露门槛、分段、发布批次这些），
 * 也读规则型变更此刻生效的内容（它的数据库账号对业务库整库只读）；参数的提交、复核、生效都不在这里。
 * 启动方式和冒烟测试一样，共用一个已经起好的应用。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "springdoc.api-docs.enabled=true")
@ContextConfiguration(initializers = SdpTestEnvInitializer.class)
@SdpIntegrationTest
class AggregatorParamWiringTest {

    @Autowired
    private ApplicationContext context;

    @Test
    void 能读平台参数和规则内容_没有变更管理的组件() {
        assertThat(context.getBean(ParamReader.class)).isInstanceOf(CachedParamReader.class);
        assertThat(context.containsBean(ParamBeans.PLATFORM_EFFECTIVE_STORE)).isTrue();
        assertThat(context.containsBean(ParamBeans.RULE_EFFECTIVE_STORE)).isTrue();
        assertThat(context.getBean(EffectiveContentReader.class)).isInstanceOf(StoredEffectiveContentReader.class);
        assertThat(context.getBeansOfType(ParamHistory.class)).isEmpty();
        assertThat(context.getBeansOfType(ParamChangeStore.class)).isEmpty();
        assertThat(context.getBeansOfType(ParamChangeService.class)).isEmpty();
        assertThat(context.getBeansOfType(ParamActivator.class)).isEmpty();
        assertThat(context.getBeansOfType(ParamActivationScheduler.class)).isEmpty();
        assertThat(context.getBeansOfType(ChangeTypeRegistry.class)).isEmpty();
        assertThat(context.getBeansOfType(ReviewableChangeType.class)).isEmpty();
    }

    /** 读不到库时读参数的组件会报错而不是给默认值，所以读得出来就说明这个应用自己的账号查到了正式表。 */
    @Test
    void 用这个应用自己的数据库账号读得到此刻生效的整套平台参数() {
        ParamSnapshot snapshot = context.getBean(ParamReader.class).fresh();
        assertThat(snapshot.unreadableCodes()).isEmpty();
        for (ParamDefinition definition : PlatformParams.all()) {
            assertThat(snapshot.get(definition).value()).as(definition.code()).isNotBlank();
        }
        assertThat(context.getBean(ParamReader.class).snapshot().revision()).isEqualTo(snapshot.revision());
    }

    /** 现在还没有登记任何规则型变更，所以查不到内容；查得动（不报没有权限）就说明账号读得到规则内容的表。 */
    @Test
    void 用这个应用自己的数据库账号查得动规则内容的表() {
        EffectiveContentReader reader = context.getBean(EffectiveContentReader.class);
        assertThat(reader.current("IT_PARAMS_NO_SUCH_TYPE", "default")).isEmpty();
    }
}
