package com.sdp.params.disclosure.persistence.biz;

import static com.sdp.params.ParamTestKit.AUDITOR;
import static com.sdp.params.ParamTestKit.SUPER;
import static com.sdp.params.disclosure.DisclosureTestKit.HOT_ROLLED_COIL;
import static com.sdp.params.disclosure.DisclosureTestKit.PIPE;
import static com.sdp.params.disclosure.DisclosureTestKit.json;
import static com.sdp.params.disclosure.DisclosureTestKit.value;
import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.common.params.disclosure.CategoryDisclosureGranularity;
import com.sdp.common.params.disclosure.DisclosureGranularitySnapshot;
import com.sdp.params.ParamChangeStatus;
import com.sdp.params.ParamViews.ChangeView;
import com.sdp.params.disclosure.CachedDisclosureGranularityReader;
import com.sdp.params.disclosure.DisclosureGranularityChangeType;
import com.sdp.params.disclosure.DisclosureTestKit;
import com.sdp.params.persistence.biz.ParamsItDb;
import com.sdp.common.app.SdpApp;
import com.sdp.testsupport.env.SdpIntegrationTest;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * 分品类披露粒度的变更在真的 TiDB 上走一遍：提交、另一人复核、到时间生效、历史版本、读取入口，
 * 以及“参数中心认为生效了的，披露粒度的现行表里一定是新的”这一条（两边在同一个事务里写）。
 * 用业务后台自己的账号；五张表都是照迁移脚本建的临时表（it_dsc_flow_ 开头）。
 */
@SdpIntegrationTest
class DisclosureGranularityActivationIT {

    private static final String CODE = DisclosureGranularityChangeType.CODE;
    /** 变更标识各个测试各用一段，从这里往上取。 */
    private static final AtomicLong ID_BLOCK = new AtomicLong(9_620_100_000_000L);
    private static final String HOT_ROLLED_TIGHTER = json("CITY", "DAY", "SPEC_BAND", "PROVINCE", "MONTH");

    private static DisclosureItDb.Tables tables;
    private static JdbcTemplate admin;
    private static JdbcTemplate app;

    private DisclosureTestKit d;
    private JdbcDisclosureGranularityStore store;

    @BeforeAll
    static void createTables() {
        tables = DisclosureItDb.create("flow");
        admin = ParamsItDb.admin();
        app = ParamsItDb.as(SdpApp.BIZ_API);
    }

    @AfterAll
    static void dropTables() {
        tables.drop();
    }

    @BeforeEach
    void setUp() {
        tables.truncate();
        tables.seed();
        store = tables.store(app);
        d = new DisclosureTestKit(tables.params().changeStore(app), tables.params().effectiveStores(app), store,
                ParamsItDb.transaction(app), ID_BLOCK.addAndGet(1_000_000L));
    }

    private CategoryDisclosureGranularity current(String categoryCode) {
        return store.findAll().stream().filter(row -> row.categoryCode().equals(categoryCode)).findFirst()
                .orElseThrow();
    }

    private String ruleValue(String categoryCode) {
        return admin.query("SELECT param_value FROM " + tables.params().rule()
                + " WHERE param_type = ? AND object_key = ?", (rs, n) -> rs.getString(1), CODE, categoryCode)
                .stream().findFirst().orElse(null);
    }

    @Test
    void 收紧的变更_提交_另一人复核_当场生效_四处一起变_读取入口读到新的() {
        ChangeView submitted = d.kit.as(AUDITOR, () -> d.kit.service.submit(d.now(HOT_ROLLED_COIL, HOT_ROLLED_TIGHTER)));
        assertThat(submitted.change().beforeValue()).isEqualTo(json("CITY", "DAY", "SPEC_BAND", "CITY", "TEN_DAY"));
        assertThat(current(HOT_ROLLED_COIL).versionNo()).isZero();

        ChangeView approved = d.kit.as(SUPER, () -> d.kit.service.approve(submitted.change().changeId(), "同意"));

        assertThat(approved.change().status()).isEqualTo(ParamChangeStatus.EFFECTIVE);
        assertThat(approved.change().versionNo()).isEqualTo(1);
        CategoryDisclosureGranularity row = current(HOT_ROLLED_COIL);
        assertThat(row.granularity()).isEqualTo(value("CITY", "DAY", "SPEC_BAND", "PROVINCE", "MONTH"));
        assertThat(row.versionNo()).isEqualTo(1);
        assertThat(row.effectiveFrom()).isEqualTo(d.kit.now());
        assertThat(row.changeId()).isEqualTo(submitted.change().changeId());
        assertThat(ruleValue(HOT_ROLLED_COIL)).isEqualTo(HOT_ROLLED_TIGHTER);
        assertThat(d.history.versions(HOT_ROLLED_COIL)).extracting(CategoryDisclosureGranularity::versionNo)
                .containsExactly(1, 0);
        assertThat(d.history.at(HOT_ROLLED_COIL, d.kit.now().minusSeconds(1)).versionNo()).isZero();
        assertThat(d.history.at(HOT_ROLLED_COIL, d.kit.now()).versionNo()).isEqualTo(1);

        DisclosureGranularitySnapshot snapshot = new CachedDisclosureGranularityReader(store, d.paramReader,
                d.kit.paramClock, Duration.ofSeconds(5)).snapshot();
        assertThat(snapshot.configured(HOT_ROLLED_COIL).versionNo()).isEqualTo(1);
        assertThat(snapshot.effective(HOT_ROLLED_COIL))
                .isEqualTo(value("CITY", "DAY", "SPEC_BAND", "PROVINCE", "MONTH"));
        assertThat(snapshot.configured(PIPE).versionNo()).isZero();
        assertThat(snapshot.revision()).isEqualTo(1);
    }

    @Test
    void 放宽的变更_公告期满到时间才生效_连着两版的版本号递增() {
        LocalDateTime effectiveAt = d.kit.now().plusDays(7);
        // 钢管的起步值是地级市、日、规格段、省、旬（整周期已经是最细的一档）：把品名以下可组合的地区从省放到地级市
        String looser = json("CITY", "DAY", "SPEC_BAND", "CITY", "TEN_DAY");
        ChangeView submitted = d.kit.as(AUDITOR, () -> d.kit.service.submit(d.at(PIPE, looser, effectiveAt, null)));
        d.kit.as(SUPER, () -> d.kit.service.approve(submitted.change().changeId(), "同意"));

        assertThat(d.kit.activator.activateDue()).isZero();
        assertThat(current(PIPE).versionNo()).isZero();
        assertThat(ruleValue(PIPE)).isNull();

        d.kit.clock.set(effectiveAt);
        assertThat(d.kit.activator.activateDue()).isEqualTo(1);
        assertThat(current(PIPE).granularity()).isEqualTo(value("CITY", "DAY", "SPEC_BAND", "CITY", "TEN_DAY"));
        assertThat(current(PIPE).effectiveFrom()).isEqualTo(effectiveAt);

        // 一小时以后再收紧回去：第二版
        d.kit.clock.set(effectiveAt.plusHours(1));
        ChangeView back = d.kit.as(AUDITOR, () -> d.kit.service.submit(
                d.now(PIPE, json("CITY", "DAY", "SPEC_BAND", "PROVINCE", "MONTH"))));
        d.kit.as(SUPER, () -> d.kit.service.approve(back.change().changeId(), "同意"));
        assertThat(current(PIPE).versionNo()).isEqualTo(2);
        assertThat(d.history.versions(PIPE)).extracting(CategoryDisclosureGranularity::versionNo)
                .containsExactly(2, 1, 0);
        assertThat(d.history.at(PIPE, effectiveAt.minusNanos(1_000_000)).versionNo()).isZero();
        assertThat(d.history.at(PIPE, effectiveAt).versionNo()).isEqualTo(1);
        assertThat(d.history.at(PIPE, effectiveAt.plusHours(1)).versionNo()).isEqualTo(2);
    }

    @Test
    void 披露粒度的表写不进去时_整条生效回滚_变更还是待生效_排除以后下一轮生效() {
        LocalDateTime effectiveAt = d.kit.now().plusDays(1);
        ChangeView submitted = d.kit.as(AUDITOR,
                () -> d.kit.service.submit(d.at(HOT_ROLLED_COIL, HOT_ROLLED_TIGHTER, effectiveAt, 0)));
        d.kit.as(SUPER, () -> d.kit.service.approve(submitted.change().changeId(), "同意"));
        // 故意在版本表里先放一行 1 版，让生效时的写入撞主键
        admin.update("INSERT INTO " + tables.version() + " (category_code, version_no, finest_region, finest_time, "
                + "spec_level, sub_product_region, whole_period, effective_from, change_id, created_at) "
                + "VALUES ('HOT_ROLLED_COIL', 1, 'PROVINCE', 'MONTH', 'PRODUCT', 'PROVINCE', 'YEAR', NOW(3), 1, NOW(3))");
        d.kit.clock.set(effectiveAt);

        assertThat(d.kit.activator.activateDue()).isZero();

        // 一起不成：变更单还是待生效、没有版本号；参数中心的现行内容没有写；披露粒度的现行表还是起步值
        ChangeView after = d.kit.as(SUPER, () -> d.kit.service.get(submitted.change().changeId()));
        assertThat(after.change().status()).isEqualTo(ParamChangeStatus.PENDING_EFFECTIVE);
        assertThat(after.change().versionNo()).isNull();
        assertThat(ruleValue(HOT_ROLLED_COIL)).isNull();
        assertThat(current(HOT_ROLLED_COIL).versionNo()).isZero();
        assertThat(current(HOT_ROLLED_COIL).granularity())
                .isEqualTo(value("CITY", "DAY", "SPEC_BAND", "CITY", "TEN_DAY"));

        // 把那一行拿掉，下一轮就生效
        admin.update("DELETE FROM " + tables.version() + " WHERE category_code = 'HOT_ROLLED_COIL' AND version_no = 1");
        assertThat(d.kit.activator.activateDue()).isEqualTo(1);
        assertThat(current(HOT_ROLLED_COIL).versionNo()).isEqualTo(1);
        assertThat(ruleValue(HOT_ROLLED_COIL)).isEqualTo(HOT_ROLLED_TIGHTER);
    }

    @Test
    void 起步值从版本表的0版来_提交时的变更前内容就是它() {
        assertThat(d.type.defaultValue(HOT_ROLLED_COIL)).contains(json("CITY", "DAY", "SPEC_BAND", "CITY", "TEN_DAY"));
        // 整周期：需求文档 V0.14 所有大类都是旬
        assertThat(d.type.defaultValue("STAINLESS_STEEL"))
                .contains(json("PROVINCE", "TEN_DAY", "PRODUCT", "PROVINCE", "TEN_DAY"));
        // 表里没有的大类：兜底的一组
        assertThat(d.type.defaultValue("T_M4_03_NEW"))
                .contains(json("PROVINCE", "TEN_DAY", "PRODUCT", "PROVINCE", "TEN_DAY"));
    }
}
