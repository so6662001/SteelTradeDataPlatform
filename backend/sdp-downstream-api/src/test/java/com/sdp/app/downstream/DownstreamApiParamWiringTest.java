package com.sdp.app.downstream;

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
import com.sdp.testsupport.env.SdpIntegrationTest;
import com.sdp.testsupport.env.SdpTestEnvInitializer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.test.context.ContextConfiguration;

/**
 * 参数中心在下游业务服务里怎么接的：这个应用只读此刻生效的平台参数（报送达标参数、无库存经营标记的参数，以及披露规则公示要展示的披露参数），
 * 它的数据库账号对 param_effective 只有查询权限，对变更单和规则内容两张表没有任何权限，
 * 所以只有读参数的组件，没有提交、复核、生效、历史版本、规则内容的组件。
 * 启动方式和冒烟测试一样，共用一个已经起好的应用。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "springdoc.api-docs.enabled=true")
@ContextConfiguration(initializers = SdpTestEnvInitializer.class)
@SdpIntegrationTest
class DownstreamApiParamWiringTest {

    @Autowired
    private ApplicationContext context;

    @Test
    void 只有读平台参数的组件_没有变更管理和规则内容的组件() {
        assertThat(context.getBean(ParamReader.class)).isInstanceOf(CachedParamReader.class);
        assertThat(context.containsBean(ParamBeans.PLATFORM_EFFECTIVE_STORE)).isTrue();
        assertThat(context.containsBean(ParamBeans.RULE_EFFECTIVE_STORE)).isFalse();
        assertThat(context.getBeansOfType(EffectiveContentReader.class)).isEmpty();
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
}
