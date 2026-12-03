package com.sdp.app.aggregator;

import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.common.params.disclosure.CategoryDisclosureGranularity;
import com.sdp.common.params.disclosure.DisclosureGranularity;
import com.sdp.common.params.disclosure.DisclosureGranularityReader;
import com.sdp.common.params.disclosure.DisclosureGranularitySnapshot;
import com.sdp.common.params.disclosure.DisclosureSubProductRegion;
import com.sdp.common.params.disclosure.DisclosureWholePeriod;
import com.sdp.params.disclosure.CachedDisclosureGranularityReader;
import com.sdp.params.disclosure.DisclosureGranularityChangeType;
import com.sdp.params.disclosure.DisclosureGranularityHistory;
import com.sdp.testsupport.env.SdpIntegrationTest;
import com.sdp.testsupport.env.SdpTestEnvInitializer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.test.context.ContextConfiguration;

/**
 * 分品类披露粒度在聚合服务里怎么接的（T-M4-03）：只有读取入口（聚合服务的数据库账号对业务库整库只读，
 * 读得到 disclosure_granularity），变更的登记、历史版本都不在这里。启动方式和冒烟测试一样，共用一个已经起好的应用。
 * 只读正式的表，不写。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "springdoc.api-docs.enabled=true")
@ContextConfiguration(initializers = SdpTestEnvInitializer.class)
@SdpIntegrationTest
class AggregatorDisclosureGranularityWiringTest {

    @Autowired
    private ApplicationContext context;

    @Test
    void 有读取入口_没有变更管理的组件() {
        assertThat(context.getBean(DisclosureGranularityReader.class))
                .isInstanceOf(CachedDisclosureGranularityReader.class);
        assertThat(context.getBeansOfType(DisclosureGranularityChangeType.class)).isEmpty();
        assertThat(context.getBeansOfType(DisclosureGranularityHistory.class)).isEmpty();
    }

    /** 读不到库时读取入口会报错而不是给起步值，所以读得出来就说明这个应用自己的账号查到了正式表。 */
    @Test
    void 用这个应用自己的数据库账号读得到各大类现行的披露粒度() {
        DisclosureGranularitySnapshot snapshot = context.getBean(DisclosureGranularityReader.class).fresh();

        assertThat(snapshot.all()).extracting(CategoryDisclosureGranularity::categoryCode)
                .contains("CONSTRUCTION_STEEL", "HOT_ROLLED_COIL", "STAINLESS_STEEL", "AUX_MATERIAL");
        // 整周期的全平台默认值也读得到（平台参数 disclosure.wholePeriod，T-M4-25）
        assertThat(snapshot.defaultWholePeriod()).isIn((Object[]) DisclosureWholePeriod.values());
        for (CategoryDisclosureGranularity row : snapshot.all()) {
            // 实际执行的整周期只会是旬、月、季、年，不比全平台默认值更细；单独设的可以没有（跟默认值）。
            // 品名以下实际执行的地区一定是全国（T-M4-24），不管表里这一行执行过 V282 没有。
            DisclosureGranularity effective = snapshot.effective(row.categoryCode());
            assertThat(effective.wholePeriod()).as(row.categoryCode()).isIn(
                    (Object[]) DisclosureWholePeriod.values());
            assertThat(effective.wholePeriod().finerThan(snapshot.defaultWholePeriod())).as(row.categoryCode())
                    .isFalse();
            assertThat(effective.subProductRegion()).as(row.categoryCode())
                    .isEqualTo(DisclosureSubProductRegion.NATIONAL);
            assertThat(snapshot.effective(row.categoryCode()).finestRegion().finerThan(snapshot.globalRegion()))
                    .as(row.categoryCode()).isFalse();
            assertThat(snapshot.effective(row.categoryCode()).finestTime().finerThan(snapshot.globalTime()))
                    .as(row.categoryCode()).isFalse();
        }
        // 表里没有的大类：兜底的一组（品名以下只到全国；整周期不单独设，跟全平台默认值）
        assertThat(snapshot.configured("T_M4_03_NO_SUCH").granularity())
                .isEqualTo(DisclosureGranularity.FALLBACK);
        assertThat(snapshot.configured("T_M4_03_NO_SUCH").granularity().wholePeriodSet()).isFalse();
        assertThat(snapshot.effective("T_M4_03_NO_SUCH").wholePeriod()).isEqualTo(snapshot.defaultWholePeriod());
        assertThat(snapshot.effective("T_M4_03_NO_SUCH").subProductRegion())
                .isEqualTo(DisclosureSubProductRegion.NATIONAL);
        assertThat(context.getBean(DisclosureGranularityReader.class).snapshot().revision())
                .isEqualTo(snapshot.revision());
    }
}
