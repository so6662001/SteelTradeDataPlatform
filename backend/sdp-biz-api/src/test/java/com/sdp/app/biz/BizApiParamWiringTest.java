package com.sdp.app.biz;

import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.common.params.EffectiveContentReader;
import com.sdp.common.params.ParamHistory;
import com.sdp.common.params.ParamReader;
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
 * 参数中心在业务后台里怎么接的（默认配置，什么开关都不动）：参数的提交、复核、生效、历史版本都在这里，
 * 生效任务默认就在跑。别的五个应用只有读的组件，见各自的接线测试。
 * 启动方式和冒烟测试一样，共用一个已经起好的应用。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "springdoc.api-docs.enabled=true")
@ContextConfiguration(initializers = SdpTestEnvInitializer.class)
@SdpIntegrationTest
class BizApiParamWiringTest {

    @Autowired
    private ApplicationContext context;

    @Test
    void 读参数_变更管理_历史版本_规则内容的组件都有_生效任务默认在跑() {
        assertThat(context.getBean(ParamReader.class)).isInstanceOf(CachedParamReader.class);
        assertThat(context.containsBean(ParamBeans.PLATFORM_EFFECTIVE_STORE)).isTrue();
        assertThat(context.containsBean(ParamBeans.RULE_EFFECTIVE_STORE)).isTrue();
        assertThat(context.getBeansOfType(EffectiveContentReader.class)).hasSize(1);
        assertThat(context.getBeansOfType(ParamHistory.class)).hasSize(1);
        assertThat(context.getBeansOfType(ParamChangeStore.class)).hasSize(1);
        assertThat(context.getBeansOfType(ParamChangeService.class)).hasSize(1);
        assertThat(context.getBeansOfType(ParamActivator.class)).hasSize(1);
        assertThat(context.getBean(ParamActivationScheduler.class).isRunning()).isTrue();
    }

    /** 后面的任务登记了新的变更类型，这里不用改：只看平台参数在不在、是不是排在最前面。 */
    @Test
    void 平台参数这一种变更类型登记了_排在最前面() {
        assertThat(context.getBeansOfType(ReviewableChangeType.class).values())
                .extracting(ReviewableChangeType::code).contains(PlatformParams.CHANGE_TYPE);
        assertThat(context.getBean(ChangeTypeRegistry.class).all().get(0).code())
                .isEqualTo(PlatformParams.CHANGE_TYPE);
    }
}
