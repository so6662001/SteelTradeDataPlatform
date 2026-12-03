package com.sdp.params.disclosure.persistence.biz;

import static com.sdp.params.ParamTestKit.AUDITOR;
import static com.sdp.params.ParamTestKit.SUPER;
import static com.sdp.params.disclosure.DisclosureTestKit.HOT_ROLLED_COIL;
import static com.sdp.params.disclosure.DisclosureTestKit.PIPE;
import static com.sdp.params.disclosure.DisclosureTestKit.STAINLESS_STEEL;
import static com.sdp.params.disclosure.DisclosureTestKit.json;
import static com.sdp.params.disclosure.DisclosureTestKit.value;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import com.sdp.common.params.ChangeDirection;
import com.sdp.common.params.PlatformParams;
import com.sdp.common.params.disclosure.CategoryDisclosureGranularity;
import com.sdp.common.params.disclosure.DisclosureGranularity;
import com.sdp.common.params.disclosure.DisclosureGranularitySnapshot;
import com.sdp.common.params.disclosure.DisclosureWholePeriod;
import com.sdp.params.ParamChangeImpact;
import com.sdp.params.ParamChangeStatus;
import com.sdp.params.ParamViews.ChangeView;
import com.sdp.params.disclosure.CachedDisclosureGranularityReader;
import com.sdp.params.disclosure.DisclosureGranularityChangeType;
import com.sdp.params.disclosure.DisclosureGranularityStore;
import com.sdp.params.disclosure.DisclosureRuleErrorCode;
import com.sdp.params.disclosure.DisclosureTestKit;
import com.sdp.params.persistence.biz.ParamsItDb;
import com.sdp.common.app.SdpApp;
import com.sdp.testsupport.env.SdpIntegrationTest;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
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
    private static final String HOT_ROLLED_TIGHTER = json("CITY", "DAY", "SPEC_BAND", "NATIONAL", "MONTH");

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
        assertThat(submitted.change().beforeValue()).isEqualTo(json("CITY", "DAY", "SPEC_BAND", "NATIONAL", null));
        assertThat(current(HOT_ROLLED_COIL).versionNo()).isZero();

        ChangeView approved = d.kit.as(SUPER, () -> d.kit.service.approve(submitted.change().changeId(), "同意"));

        assertThat(approved.change().status()).isEqualTo(ParamChangeStatus.EFFECTIVE);
        assertThat(approved.change().versionNo()).isEqualTo(1);
        CategoryDisclosureGranularity row = current(HOT_ROLLED_COIL);
        assertThat(row.granularity()).isEqualTo(value("CITY", "DAY", "SPEC_BAND", "NATIONAL", "MONTH"));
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
                .isEqualTo(value("CITY", "DAY", "SPEC_BAND", "NATIONAL", "MONTH"));
        assertThat(snapshot.configured(PIPE).versionNo()).isZero();
        assertThat(snapshot.revision()).isEqualTo(1);
    }

    @Test
    void 放宽的变更_公告期满到时间才生效_连着两版的版本号递增() {
        LocalDateTime effectiveAt = d.kit.now().plusDays(7);
        // 不锈钢的起步值是省、旬、品名；品名以下全国、整周期不单独设：把品名一级的最细地区从省放到地级市
        String looser = json("CITY", "TEN_DAY", "PRODUCT", "NATIONAL", null);
        ChangeView submitted = d.kit.as(AUDITOR,
                () -> d.kit.service.submit(d.at(STAINLESS_STEEL, looser, effectiveAt, null)));
        assertThat(submitted.change().direction()).isEqualTo(ChangeDirection.LOOSEN);
        d.kit.as(SUPER, () -> d.kit.service.approve(submitted.change().changeId(), "同意"));

        assertThat(d.kit.activator.activateDue()).isZero();
        assertThat(current(STAINLESS_STEEL).versionNo()).isZero();
        assertThat(ruleValue(STAINLESS_STEEL)).isNull();

        d.kit.clock.set(effectiveAt);
        assertThat(d.kit.activator.activateDue()).isEqualTo(1);
        assertThat(current(STAINLESS_STEEL).granularity())
                .isEqualTo(value("CITY", "TEN_DAY", "PRODUCT", "NATIONAL", null));
        assertThat(current(STAINLESS_STEEL).effectiveFrom()).isEqualTo(effectiveAt);
        assertThat(ruleValue(STAINLESS_STEEL)).isEqualTo(looser).endsWith("\"wholePeriod\":null}");

        // 一小时以后再收紧回去，顺便单独设整周期月：第二版
        d.kit.clock.set(effectiveAt.plusHours(1));
        ChangeView back = d.kit.as(AUDITOR, () -> d.kit.service.submit(
                d.now(STAINLESS_STEEL, json("PROVINCE", "TEN_DAY", "PRODUCT", "NATIONAL", "MONTH"))));
        d.kit.as(SUPER, () -> d.kit.service.approve(back.change().changeId(), "同意"));
        assertThat(current(STAINLESS_STEEL).versionNo()).isEqualTo(2);
        assertThat(current(STAINLESS_STEEL).granularity().wholePeriod()).isEqualTo(DisclosureWholePeriod.MONTH);
        assertThat(d.history.versions(STAINLESS_STEEL)).extracting(CategoryDisclosureGranularity::versionNo)
                .containsExactly(2, 1, 0);
        assertThat(d.history.at(STAINLESS_STEEL, effectiveAt.minusNanos(1_000_000)).versionNo()).isZero();
        assertThat(d.history.at(STAINLESS_STEEL, effectiveAt).versionNo()).isEqualTo(1);
        assertThat(d.history.at(STAINLESS_STEEL, effectiveAt.plusHours(1)).versionNo()).isEqualTo(2);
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
                .isEqualTo(value("CITY", "DAY", "SPEC_BAND", "NATIONAL", null));

        // 把那一行拿掉，下一轮就生效
        admin.update("DELETE FROM " + tables.version() + " WHERE category_code = 'HOT_ROLLED_COIL' AND version_no = 1");
        assertThat(d.kit.activator.activateDue()).isEqualTo(1);
        assertThat(current(HOT_ROLLED_COIL).versionNo()).isEqualTo(1);
        assertThat(ruleValue(HOT_ROLLED_COIL)).isEqualTo(HOT_ROLLED_TIGHTER);
    }

    @Test
    void 起步值从版本表的0版来_提交时的变更前内容就是它() {
        assertThat(d.type.defaultValue(HOT_ROLLED_COIL)).contains(json("CITY", "DAY", "SPEC_BAND", "NATIONAL", null));
        // 整周期：所有大类都不单独设，跟全平台默认值（起步值旬）
        assertThat(d.type.defaultValue("STAINLESS_STEEL"))
                .contains(json("PROVINCE", "TEN_DAY", "PRODUCT", "NATIONAL", null));
        // 表里没有的大类：兜底的一组
        assertThat(d.type.defaultValue("T_M4_03_NEW"))
                .contains(json("PROVINCE", "TEN_DAY", "PRODUCT", "NATIONAL", null));
    }

    // ---------------------------------------------------------------- T-M4-24、T-M4-25

    @Test
    void 带省或地级市的变更_连真库也不收_变更单表里一行都没有多() {
        int before = admin.queryForObject("SELECT COUNT(*) FROM " + tables.params().change(), Integer.class);

        d.kit.rejected(AUDITOR, () -> d.kit.service.submit(
                d.now(HOT_ROLLED_COIL, json("CITY", "DAY", "SPEC_BAND", "PROVINCE", "MONTH"))),
                DisclosureRuleErrorCode.SUB_PRODUCT_REGION_NOT_NATIONAL);
        d.kit.rejected(AUDITOR, () -> d.kit.service.submit(d.at(PIPE,
                json("CITY", "DAY", "SPEC_BAND", "CITY", null), d.kit.now().plusDays(7), 7)),
                DisclosureRuleErrorCode.SUB_PRODUCT_REGION_NOT_NATIONAL);

        assertThat(admin.queryForObject("SELECT COUNT(*) FROM " + tables.params().change(), Integer.class))
                .isEqualTo(before);
        assertThat(store.findAll()).extracting(CategoryDisclosureGranularity::versionNo).containsOnly(0);
    }

    @Test
    void 全平台默认值走参数中心改粗_复核通过即生效_各大类实际执行的跟着变_两张表一行都不动() {
        List<Map<String, Object>> currentBefore = admin.queryForList("SELECT * FROM " + tables.current()
                + " ORDER BY category_code");
        List<Map<String, Object>> versionBefore = admin.queryForList("SELECT * FROM " + tables.version()
                + " ORDER BY category_code, version_no");
        CachedDisclosureGranularityReader reader = new CachedDisclosureGranularityReader(store, d.paramReader,
                d.kit.paramClock, Duration.ZERO);
        assertThat(reader.snapshot().effective(HOT_ROLLED_COIL).wholePeriod()).isEqualTo(DisclosureWholePeriod.TEN_DAY);

        ChangeView submitted = d.kit.as(AUDITOR,
                () -> d.kit.service.submit(d.kit.platformNow("disclosure.wholePeriod", "MONTH")));
        assertThat(submitted.change().direction()).isEqualTo(ChangeDirection.TIGHTEN);
        // 待复核：读取入口还按旬
        assertThat(reader.snapshot().effective(HOT_ROLLED_COIL).wholePeriod()).isEqualTo(DisclosureWholePeriod.TEN_DAY);
        d.kit.as(SUPER, () -> d.kit.service.approve(submitted.change().changeId(), "同意"));

        DisclosureGranularitySnapshot snapshot = reader.snapshot();
        assertThat(snapshot.defaultWholePeriod()).isEqualTo(DisclosureWholePeriod.MONTH);
        for (CategoryDisclosureGranularity row : snapshot.all()) {
            assertThat(snapshot.effective(row.categoryCode()).wholePeriod()).as(row.categoryCode())
                    .isEqualTo(DisclosureWholePeriod.MONTH);
            assertThat(row.granularity().wholePeriodSet()).as(row.categoryCode()).isFalse();
        }
        assertThat(admin.queryForList("SELECT * FROM " + tables.current() + " ORDER BY category_code"))
                .isEqualTo(currentBefore);
        assertThat(admin.queryForList("SELECT * FROM " + tables.version() + " ORDER BY category_code, version_no"))
                .isEqualTo(versionBefore);
        assertThat(admin.queryForObject("SELECT param_value FROM " + tables.params().effective()
                + " WHERE param_type = ? AND object_key = 'disclosure.wholePeriod'", String.class,
                PlatformParams.CHANGE_TYPE)).isEqualTo("MONTH");
    }

    @Test
    void 默认值是月时_大类单独设旬的不收_单独设季的走完流程_库里记的是季_默认值再改粗到年时它随着变成单独设年() {
        approvePlatform("MONTH");
        CachedDisclosureGranularityReader reader = new CachedDisclosureGranularityReader(store, d.paramReader,
                d.kit.paramClock, Duration.ZERO);

        d.kit.rejected(AUDITOR, () -> d.kit.service.submit(d.at(PIPE,
                json("CITY", "DAY", "SPEC_BAND", "NATIONAL", "TEN_DAY"), d.kit.now().plusDays(7), 7)),
                DisclosureRuleErrorCode.WHOLE_PERIOD_FINER_THAN_DEFAULT);

        ChangeView own = d.kit.as(AUDITOR, () -> d.kit.service.submit(
                d.now(PIPE, json("CITY", "DAY", "SPEC_BAND", "NATIONAL", "QUARTER"))));
        assertThat(own.change().direction()).isEqualTo(ChangeDirection.TIGHTEN);
        d.kit.as(SUPER, () -> d.kit.service.approve(own.change().changeId(), "同意"));
        assertThat(admin.queryForObject("SELECT whole_period FROM " + tables.current()
                + " WHERE category_code = 'PIPE'", String.class)).isEqualTo("QUARTER");
        assertThat(reader.snapshot().effective(PIPE).wholePeriod()).isEqualTo(DisclosureWholePeriod.QUARTER);
        assertThat(reader.snapshot().effective(HOT_ROLLED_COIL).wholePeriod()).isEqualTo(DisclosureWholePeriod.MONTH);

        d.kit.clock.advance(Duration.ofDays(1));
        approvePlatform("YEAR");

        // 业务方 2026-12-03 确认：随新默认值一起变粗，仍算单独设；原来的季留在上一个版本里
        DisclosureGranularitySnapshot snapshot = reader.snapshot();
        assertThat(snapshot.effective(PIPE).wholePeriod()).isEqualTo(DisclosureWholePeriod.YEAR);
        assertThat(snapshot.configured(PIPE).granularity().wholePeriod()).isEqualTo(DisclosureWholePeriod.YEAR);
        assertThat(snapshot.configured(PIPE).versionNo()).isEqualTo(2);
        assertThat(admin.queryForObject("SELECT whole_period FROM " + tables.current()
                + " WHERE category_code = 'PIPE'", String.class)).isEqualTo("YEAR");
        assertThat(admin.queryForList("SELECT whole_period FROM " + tables.version()
                + " WHERE category_code = 'PIPE' ORDER BY version_no", String.class))
                .containsExactly(null, "QUARTER", "YEAR");
        assertThat(ruleValue(PIPE)).isEqualTo(json("CITY", "DAY", "SPEC_BAND", "NATIONAL", "YEAR"));
    }

    @Test
    void 默认值由旬改月_单独设旬的大类在同一个事务里变成单独设月_变更单带着清单_默认值再改回旬它不跟() {
        ownTenDay(HOT_ROLLED_COIL);
        ownTenDay(PIPE);
        CachedDisclosureGranularityReader reader = new CachedDisclosureGranularityReader(store, d.paramReader,
                d.kit.paramClock, Duration.ZERO);

        ChangeView submitted = d.kit.as(AUDITOR,
                () -> d.kit.service.submit(d.kit.platformNow("disclosure.wholePeriod", "MONTH")));
        // 清单存在变更单的 impact 列里，从库里读回来是一样的
        String stored = admin.queryForObject("SELECT impact FROM " + tables.params().change()
                + " WHERE change_id = ?", String.class, submitted.change().changeId());
        assertThat(ParamChangeImpact.parse(stored).items()).extracting(ParamChangeImpact.Item::objectKey,
                ParamChangeImpact.Item::from, ParamChangeImpact.Item::to)
                .containsExactlyInAnyOrder(tuple(HOT_ROLLED_COIL, "TEN_DAY", "MONTH"), tuple(PIPE, "TEN_DAY", "MONTH"));
        assertThat(d.kit.as(SUPER, () -> d.kit.service.get(submitted.change().changeId())).change().impact())
                .isEqualTo(stored);
        // 提交时不写：两个大类还是单独设旬
        assertThat(current(HOT_ROLLED_COIL).granularity().wholePeriod()).isEqualTo(DisclosureWholePeriod.TEN_DAY);

        d.kit.as(SUPER, () -> d.kit.service.approve(submitted.change().changeId(), "同意"));

        for (String category : List.of(HOT_ROLLED_COIL, PIPE)) {
            CategoryDisclosureGranularity row = current(category);
            assertThat(row.granularity().wholePeriod()).as(category).isEqualTo(DisclosureWholePeriod.MONTH);
            assertThat(row.versionNo()).as(category).isEqualTo(2);
            assertThat(row.changeId()).as(category).isEqualTo(submitted.change().changeId());
            assertThat(admin.queryForList("SELECT whole_period FROM " + tables.version()
                    + " WHERE category_code = ? ORDER BY version_no", String.class, category)).as(category)
                    .containsExactly(null, "TEN_DAY", "MONTH");
            assertThat(ruleValue(category)).as(category).endsWith("\"wholePeriod\":\"MONTH\"}");
            assertThat(reader.snapshot().effective(category).wholePeriod()).as(category)
                    .isEqualTo(DisclosureWholePeriod.MONTH);
        }
        // 没有单独设的大类两张表里都不动
        assertThat(store.findAll().stream().filter(row -> !row.granularity().wholePeriodSet())
                .map(CategoryDisclosureGranularity::versionNo)).containsOnly(0);

        // 默认值再改回旬（放宽，提前 7 天）：生效以后这两个大类仍是单独设月
        ChangeView back = d.kit.as(AUDITOR, () -> d.kit.service.submit(
                d.kit.platform("disclosure.wholePeriod", "TEN_DAY", d.kit.now().plusDays(7), null)));
        assertThat(back.change().impact()).isEqualTo("{\"items\":[]}");
        d.kit.as(SUPER, () -> d.kit.service.approve(back.change().changeId(), "同意"));
        d.kit.clock.advance(Duration.ofDays(7));
        assertThat(d.kit.activator.activateDue()).isEqualTo(1);

        DisclosureGranularitySnapshot snapshot = reader.snapshot();
        assertThat(snapshot.defaultWholePeriod()).isEqualTo(DisclosureWholePeriod.TEN_DAY);
        for (String category : List.of(HOT_ROLLED_COIL, PIPE)) {
            assertThat(current(category).granularity().wholePeriod()).as(category)
                    .isEqualTo(DisclosureWholePeriod.MONTH);
            assertThat(current(category).versionNo()).as(category).isEqualTo(2);
            assertThat(snapshot.effective(category).wholePeriod()).as(category).isEqualTo(DisclosureWholePeriod.MONTH);
        }
    }

    @Test
    void 带着大类变粗和默认值生效是一个事务_有一个大类写不进去_默认值不生效_别的大类也不动_下一轮一起成() {
        ownTenDay(HOT_ROLLED_COIL);
        ownTenDay(PIPE);
        // 另搭一套：披露粒度两张表的存取在写管材时出错（别的照常），别的存取和事务都是同一套真库的
        FailingOnCategory failing = new FailingOnCategory(store, PIPE);
        DisclosureTestKit broken = new DisclosureTestKit(tables.params().changeStore(app),
                tables.params().effectiveStores(app), failing, ParamsItDb.transaction(app),
                ID_BLOCK.addAndGet(1_000_000L));
        broken.kit.clock.set(d.kit.now());
        CachedDisclosureGranularityReader reader = new CachedDisclosureGranularityReader(store, broken.paramReader,
                broken.kit.paramClock, Duration.ZERO);
        LocalDateTime effectiveAt = broken.kit.now().plusDays(1);
        ChangeView submitted = broken.kit.as(AUDITOR, () -> broken.kit.service.submit(
                broken.kit.platform("disclosure.wholePeriod", "MONTH", effectiveAt, null)));
        broken.kit.as(SUPER, () -> broken.kit.service.approve(submitted.change().changeId(), "同意"));
        broken.kit.clock.set(effectiveAt);

        failing.armed = true;
        assertThat(broken.kit.activator.activateDue()).isZero();

        // 整个事务回滚：默认值还是旬，变更还在待生效，先写的那个大类也没有变
        assertThat(admin.queryForObject("SELECT status FROM " + tables.params().change() + " WHERE change_id = ?",
                String.class, submitted.change().changeId())).isEqualTo("PENDING_EFFECTIVE");
        assertThat(admin.queryForObject("SELECT COUNT(*) FROM " + tables.params().effective()
                + " WHERE object_key = 'disclosure.wholePeriod'", Integer.class)).isZero();
        assertThat(reader.snapshot().defaultWholePeriod()).isEqualTo(DisclosureWholePeriod.TEN_DAY);
        for (String category : List.of(HOT_ROLLED_COIL, PIPE)) {
            assertThat(current(category).granularity().wholePeriod()).as(category)
                    .isEqualTo(DisclosureWholePeriod.TEN_DAY);
            assertThat(current(category).versionNo()).as(category).isEqualTo(1);
            assertThat(ruleValue(category)).as(category).endsWith("\"wholePeriod\":\"TEN_DAY\"}");
        }

        failing.armed = false;
        assertThat(broken.kit.activator.activateDue()).isEqualTo(1);
        assertThat(reader.snapshot().defaultWholePeriod()).isEqualTo(DisclosureWholePeriod.MONTH);
        for (String category : List.of(HOT_ROLLED_COIL, PIPE)) {
            assertThat(current(category).granularity().wholePeriod()).as(category)
                    .isEqualTo(DisclosureWholePeriod.MONTH);
            assertThat(current(category).versionNo()).as(category).isEqualTo(2);
        }
    }

    /** 让这个大类单独设成旬（默认值是旬时实际执行的不变，收紧类，复核通过后即生效）。 */
    private void ownTenDay(String categoryCode) {
        DisclosureGranularity now = current(categoryCode).granularity();
        ChangeView submitted = d.kit.as(AUDITOR, () -> d.kit.service.submit(d.now(categoryCode,
                json(now.finestRegion().name(), now.finestTime().name(), now.specLevel().name(), "NATIONAL",
                        "TEN_DAY"))));
        d.kit.as(SUPER, () -> d.kit.service.approve(submitted.change().changeId(), "同意"));
        assertThat(current(categoryCode).granularity().wholePeriod()).isEqualTo(DisclosureWholePeriod.TEN_DAY);
    }

    /** 包在真的存取外面：打开以后，写指定的那个大类时出错。 */
    private static final class FailingOnCategory implements DisclosureGranularityStore {

        private final DisclosureGranularityStore delegate;
        private final String categoryCode;
        private volatile boolean armed;

        private FailingOnCategory(DisclosureGranularityStore delegate, String categoryCode) {
            this.delegate = delegate;
            this.categoryCode = categoryCode;
        }

        @Override
        public List<CategoryDisclosureGranularity> findAll() {
            return delegate.findAll();
        }

        @Override
        public List<CategoryDisclosureGranularity> versions(String code) {
            return delegate.versions(code);
        }

        @Override
        public Optional<CategoryDisclosureGranularity> version(String code, int versionNo) {
            return delegate.version(code, versionNo);
        }

        @Override
        public void record(CategoryDisclosureGranularity version, LocalDateTime now) {
            if (armed && categoryCode.equals(version.categoryCode())) {
                throw new IllegalStateException("写不进去（测试里故意的）");
            }
            delegate.record(version, now);
        }
    }

    private void approvePlatform(String wholePeriod) {
        ChangeView submitted = d.kit.as(AUDITOR,
                () -> d.kit.service.submit(d.kit.platformNow("disclosure.wholePeriod", wholePeriod)));
        d.kit.as(SUPER, () -> d.kit.service.approve(submitted.change().changeId(), "同意"));
    }
}
