package com.sdp.enterprise.scope;

import static com.sdp.enterprise.EnterpriseTestKit.as;
import static com.sdp.enterprise.EnterpriseTestKit.assertError;
import static com.sdp.enterprise.EnterpriseTestKit.operator;
import static com.sdp.enterprise.EnterpriseTestKit.platform;
import static com.sdp.enterprise.EnterpriseTestKit.upstreamAdmin;
import static com.sdp.enterprise.scope.ScopeFixture.FIRST_REVIEWER;
import static com.sdp.enterprise.scope.ScopeFixture.NS;
import static com.sdp.enterprise.scope.ScopeFixture.PIPE;
import static com.sdp.enterprise.scope.ScopeFixture.PLATE;
import static com.sdp.enterprise.scope.ScopeFixture.STEEL;
import static com.sdp.enterprise.scope.ScopeFixture.call;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import com.sdp.common.auth.Role;
import com.sdp.common.error.CommonErrorCode;
import com.sdp.common.notify.NotificationRequest;
import com.sdp.common.notify.NotifyEvent;
import com.sdp.common.paging.KeysetPage;
import com.sdp.enterprise.qualification.MillQualification;
import com.sdp.enterprise.qualification.QualificationStatus;
import com.sdp.enterprise.qualification.RegisteredCategory;
import com.sdp.enterprise.qualification.SuspendReason;
import com.sdp.enterprise.scope.CategoryPoolLookup.LowPool;
import com.sdp.enterprise.scope.CategoryPoolLookup.PoolSize;
import com.sdp.enterprise.scope.ScopeChangeViews.BuyerCategory;
import com.sdp.enterprise.scope.ScopeChangeViews.BuyerScope;
import com.sdp.enterprise.scope.ScopeChangeViews.CategoryState;
import com.sdp.enterprise.scope.ScopeChangeViews.ChangeView;
import com.sdp.enterprise.scope.ScopeChangeViews.FrequentItem;
import com.sdp.enterprise.scope.ScopeChangeViews.FrequentView;
import com.sdp.enterprise.scope.ScopeChangeViews.LowPoolView;
import com.sdp.enterprise.scope.ScopeChangeViews.OutOfScopeItem;
import com.sdp.enterprise.scope.ScopeChangeViews.OutOfScopeView;
import com.sdp.enterprise.scope.ScopeChangeViews.Overview;
import com.sdp.enterprise.scope.ScopeChangeViews.SourceKind;
import com.sdp.enterprise.scope.persistence.biz.ScopeTables;
import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * 可见范围管理的只读入口（PG-O04、OP-26、US-O06），连真的 TiDB（it_scp_mon_ 临时表），用业务后台服务的账号：
 * 各购买主体现在的可见范围和每个大类的来源、指标卡、三项范围异常的监控。
 *
 * <p>数据池、导出在后面的任务里做：品类有效池在这里用的是替身，导出文件数没有来源。
 */
class ScopeMonitorIT {

    private static ScopeItDb db;
    private static ScopeFixture fx;

    @BeforeAll
    static void createTables() {
        db = ScopeItDb.create("it_scp_mon_");
        fx = new ScopeFixture(db);
    }

    @AfterAll
    static void dropTables() {
        if (db != null) {
            db.close();
        }
    }

    /** 指标卡和监控是全表的数：每个用例开始前把这个类自己的四张临时表清空。 */
    @BeforeEach
    void clear() {
        ScopeTables tables = db.scopeTables();
        for (String table : List.of(tables.change(), tables.category(), tables.record(), tables.outRequest())) {
            db.admin().update("DELETE FROM " + table);
        }
        fx.notifications.clear();
        fx.audit.clear();
        fx.events.clear();
        fx.pools.set(CategoryPoolLookup.UNAVAILABLE);
        fx.scopeProperties.setFrequentThreshold(2);
        fx.scopeProperties.setFrequentWindowDays(90);
        fx.scopeProperties.setOutOfScopeWindowDays(7);
    }

    // ---------------------------------------------------------------- 各购买主体现在的可见范围

    @Test
    void 列表_单体购买主体_每个大类的来源是本企业_带登记它的申请和品名有效期() {
        long ent = fx.approved(STEEL, NS);
        MillQualification qualification = fx.qualification(ent);
        String applicationNo = fx.application(qualification.currentApplicationId()).applicationNo();

        BuyerScope scope = scopeOf(fx.buyerIdOf(ent));
        assertThat(scope.buyerName()).isEqualTo(fx.buyers.buyerOf(ent).orElseThrow().name());
        assertThat(scope.group()).isFalse();
        assertThat(scope.memberCount()).isEqualTo(1);
        assertThat(scope.pendingChanges()).isZero();
        assertThat(scope.poolEnterprises()).as("数据池没有来源").isNull();
        assertThat(scope.categories()).extracting(BuyerCategory::categoryCode).containsExactly(NS, STEEL);

        BuyerCategory steel = scope.categories().get(1);
        RegisteredCategory registered = registered(ent, STEEL);
        assertThat(steel.categoryName()).isEqualTo("建筑钢材");
        assertThat(steel.steel()).isTrue();
        assertThat(steel.sourceEnterpriseId()).isEqualTo(ent);
        assertThat(steel.sourceEnterpriseName()).isEqualTo(qualification.enterpriseName());
        assertThat(steel.sourceKind()).isEqualTo(SourceKind.SELF);
        assertThat(steel.applicationNo()).isEqualTo(applicationNo);
        assertThat(steel.productIds()).containsExactly(700101L);
        assertThat(steel.productNames()).containsExactly("螺纹钢");
        assertThat(steel.validFrom()).isEqualTo(registered.validFrom());
        assertThat(steel.validTo()).isEqualTo(registered.validTo()).isEqualTo(qualification.validTo());
        assertThat(steel.state()).isEqualTo(CategoryState.EFFECTIVE);
        assertThat(steel.pendingChangeId()).isNull();
        assertThat(steel.pendingEffectiveDate()).isNull();
        assertThat(steel.categoryPool()).as("数据池没有来源").isNull();
        assertThat(scope.categories().get(0).steel()).as("配套辅材不是钢材").isFalse();
    }

    @Test
    void 列表_集团_成员带来的大类标成集团成员_两家都有的大类各占一行() {
        long head = fx.approved(STEEL, PIPE);
        long member = fx.approved(PIPE, NS);
        long buyerId = fx.buyerIdOf(head);
        fx.join(buyerId, member);

        BuyerScope scope = scopeOf(buyerId);
        assertThat(scope.group()).isTrue();
        assertThat(scope.memberCount()).isEqualTo(2);
        assertThat(scope.categories()).extracting(BuyerCategory::categoryCode, BuyerCategory::sourceEnterpriseId,
                BuyerCategory::sourceKind).containsExactly(
                        tuple(NS, member, SourceKind.GROUP_MEMBER),
                        tuple(STEEL, head, SourceKind.SELF),
                        tuple(PIPE, head, SourceKind.SELF),
                        tuple(PIPE, member, SourceKind.GROUP_MEMBER));
        // 和下游读范围的入口是一回事：并集
        assertThat(fx.scopeCodes(head)).containsExactlyElementsOf(scope.categories().stream()
                .map(BuyerCategory::categoryCode).distinct().sorted().toList());
        assertThat(scope.categories().get(0).sourceEnterpriseName())
                .isEqualTo(fx.qualification(member).enterpriseName());
    }

    @Test
    void 列表_在办的变更单_申请增加的是申请中_要减少的是待移除_执行以后跟着变() {
        long ent = fx.approved(STEEL, PIPE);
        long buyerId = fx.buyerIdOf(ent);
        ChangeView add = fx.add(ent, PLATE);
        ChangeView reduce = fx.reduce(ent, PIPE);

        BuyerScope scope = scopeOf(buyerId);
        assertThat(scope.pendingChanges()).isEqualTo(2);
        assertThat(scope.categories()).extracting(BuyerCategory::categoryCode, BuyerCategory::state).containsExactly(
                tuple(STEEL, CategoryState.EFFECTIVE),
                tuple(PLATE, CategoryState.APPLYING),
                tuple(PIPE, CategoryState.PENDING_REMOVAL));
        BuyerCategory applying = scope.categories().get(1);
        assertThat(applying.categoryName()).isEqualTo("中厚板");
        assertThat(applying.pendingChangeId()).isEqualTo(add.change().changeId());
        assertThat(applying.applicationNo()).isEqualTo(add.change().applicationNo());
        assertThat(applying.productIds()).containsExactly(700301L);
        assertThat(applying.validFrom()).as("申请中的还没有有效期").isNull();
        assertThat(applying.validTo()).isNull();
        assertThat(applying.sourceKind()).isEqualTo(SourceKind.SELF);
        BuyerCategory removing = scope.categories().get(2);
        assertThat(removing.pendingChangeId()).isEqualTo(reduce.change().changeId());
        assertThat(removing.pendingEffectiveDate()).as("还没有复核，生效日没有定").isNull();
        assertThat(removing.validFrom()).isNotNull();
        assertThat(scope.categories().get(0).pendingChangeId()).isNull();
        // 申请中的现在还看不到
        assertThat(fx.scopeCodes(ent)).containsExactly(STEEL, PIPE);

        // 减少的复核通过、明天生效：带上生效日，还是待移除
        LocalDate tomorrow = fx.today().plusDays(1);
        fx.approve(reduce.change().changeId(), tomorrow);
        removing = scopeOf(buyerId).categories().get(2);
        assertThat(removing.state()).isEqualTo(CategoryState.PENDING_REMOVAL);
        assertThat(removing.pendingEffectiveDate()).isEqualTo(tomorrow);

        // 到了生效日执行：这一行没有了
        fx.clock.advance(Duration.ofDays(1));
        assertThat(fx.executor.executeDue()).isEqualTo(1);
        scope = scopeOf(buyerId);
        assertThat(scope.pendingChanges()).isEqualTo(1);
        assertThat(scope.categories()).extracting(BuyerCategory::categoryCode, BuyerCategory::state).containsExactly(
                tuple(STEEL, CategoryState.EFFECTIVE),
                tuple(PLATE, CategoryState.APPLYING));

        // 增加的资格审核通过（待复核）还是申请中；复核通过当天生效以后是生效中，来源是那份资格变更申请
        fx.passQualification(add);
        assertThat(scopeOf(buyerId).categories().get(1).state()).isEqualTo(CategoryState.APPLYING);
        fx.approve(add.change().changeId(), null);
        scope = scopeOf(buyerId);
        assertThat(scope.pendingChanges()).isZero();
        BuyerCategory plate = scope.categories().get(1);
        assertThat(plate.state()).isEqualTo(CategoryState.EFFECTIVE);
        assertThat(plate.applicationNo()).isEqualTo(add.change().applicationNo());
        assertThat(plate.validFrom()).isEqualTo(fx.today());
        assertThat(plate.validTo()).isEqualTo(fx.qualification(ent).validTo());
        assertThat(plate.pendingChangeId()).isNull();
    }

    @Test
    void 列表_资格被暂停的企业_它的大类不在范围里_恢复以后回来() {
        long ent = fx.approved(STEEL);
        long buyerId = fx.buyerIdOf(ent);
        long qualificationId = fx.qualification(ent).qualificationId();
        as(operator(FIRST_REVIEWER), () -> fx.reviews.suspend(qualificationId, SuspendReason.values()[0], "核查中"));
        assertThat(fx.qualification(ent).status()).isEqualTo(QualificationStatus.SUSPENDED);

        assertThat(scopeOf(buyerId).categories()).isEmpty();
        assertThat(fx.scopeCodes(ent)).isEmpty();

        as(operator(FIRST_REVIEWER), () -> fx.reviews.resume(qualificationId, "核查无误"));
        assertThat(scopeOf(buyerId).categories()).extracting(BuyerCategory::categoryCode).containsExactly(STEEL);
    }

    @Test
    void 列表_数据池有来源时_带上池内企业数和各大类的品类有效池() {
        long ent = fx.approved(STEEL, PIPE);
        long other = fx.approved(STEEL);
        long buyerId = fx.buyerIdOf(ent);
        fx.pools.set(pool(Map.of(buyerId, new PoolSize(120, Map.of(STEEL, 45))), List.of()));

        BuyerScope scope = scopeOf(buyerId);
        assertThat(scope.poolEnterprises()).isEqualTo(120);
        assertThat(scope.categories().get(0).categoryPool()).as("建筑钢材").isEqualTo(45);
        assertThat(scope.categories().get(1).categoryPool()).as("数据池里没有申报经营管材的").isZero();
        // 还没有数据池的购买主体
        BuyerScope none = scopeOf(fx.buyerIdOf(other));
        assertThat(none.poolEnterprises()).isNull();
        assertThat(none.categories().get(0).categoryPool()).isNull();
    }

    @Test
    void 列表_一页一页翻_不重不漏_每页大小有界限() {
        Set<Long> mine = new HashSet<>();
        for (int i = 0; i < 3; i++) {
            mine.add(fx.buyerIdOf(fx.approved(STEEL)));
        }
        List<Long> seen = new ArrayList<>();
        String cursor = null;
        do {
            String at = cursor;
            KeysetPage<BuyerScope> page = call(operator(FIRST_REVIEWER), () -> fx.queries.buyerScopes(at, 2));
            assertThat(page.items()).hasSizeLessThanOrEqualTo(2);
            page.items().forEach(scope -> seen.add(scope.buyerId()));
            cursor = page.nextCursor();
        } while (cursor != null);
        assertThat(seen).doesNotHaveDuplicates().containsAll(mine);

        as(operator(FIRST_REVIEWER), () -> {
            assertThatThrownBy(() -> fx.queries.buyerScopes(null, 0)).isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> fx.queries.buyerScopes(null, ScopeChangeQueries.MAX_PAGE_SIZE + 1))
                    .isInstanceOf(IllegalArgumentException.class);
            assertThat(fx.queries.buyerScopes(null, ScopeChangeQueries.MAX_PAGE_SIZE).items()).isNotEmpty();
        });
    }

    // ---------------------------------------------------------------- 指标卡

    @Test
    void 指标卡_三种没办完的各数各的_办完的不算() {
        assertThat(overview()).isEqualTo(new Overview(0, 0, 0, 0, 0, 0, false, null));

        long first = fx.approved(STEEL, PIPE, PLATE);
        long second = fx.approved(STEEL, PIPE, PLATE);
        fx.add(first, NS);                                                       // 待资格审核
        fx.add(second, NS);                                                      // 待资格审核
        fx.reduce(first, PIPE);                                                  // 待复核
        fx.approve(fx.reduce(second, PIPE).change().changeId(), fx.today().plusDays(3)); // 待生效
        fx.approve(fx.reduce(second, PLATE).change().changeId(), fx.today());    // 已执行
        long withdrawn = fx.reduce(first, PLATE).change().changeId();            // 已撤回
        as(upstreamAdmin(first), () -> fx.service.withdrawByMill(withdrawn));

        Overview overview = overview();
        assertThat(overview.pendingQualification()).isEqualTo(2);
        assertThat(overview.pendingReview()).isEqualTo(1);
        assertThat(overview.pendingEffective()).isEqualTo(1);
        assertThat(overview.outOfScopeRequests()).isZero();
        assertThat(overview.outOfScopeEnterprises()).isZero();
        assertThat(overview.frequentChangeEnterprises()).isZero();
        assertThat(overview.lowPoolAvailable()).as("数据池没有来源，如实说没有").isFalse();
        assertThat(overview.lowPoolBuyers()).isNull();
    }

    // ---------------------------------------------------------------- 监控：对范围外品类的请求

    @Test
    void 范围外请求_一个键一天里第一次才告警_后面只加次数_按账号大类入口合计() {
        long ent = 9_634_101L;
        long other = 9_634_102L;
        assertThat(fx.recorder.record(ent, "虚构钢铁甲", "U:11", "张三", PIPE, ScopeRequestEntry.EXPORT)).isTrue();
        assertThat(fx.recorder.record(ent, "虚构钢铁甲", "U:11", "张三", PIPE, ScopeRequestEntry.EXPORT)).isFalse();
        assertThat(fx.recorder.record(ent, "虚构钢铁甲", "U:11", "张三", PIPE, ScopeRequestEntry.EXPORT)).isFalse();
        List<NotificationRequest> alerts = fx.notifications.of(NotifyEvent.OP_SECURITY_REVIEW_PENDING);
        assertThat(alerts).as("反复试不会刷屏").hasSize(1);
        assertThat(alerts.get(0).variables()).containsEntry("item", "范围外品类的请求");
        assertThat(alerts.get(0).enterpriseId()).as("发给平台的安全审计员，不是发给企业").isNull();

        // 换一个入口、换一个大类、换一个账号、换一家企业，都是新的键
        fx.clock.advance(Duration.ofMinutes(1));
        assertThat(fx.recorder.record(ent, "虚构钢铁甲", "U:11", "张三", PIPE, ScopeRequestEntry.PAGE)).isTrue();
        fx.clock.advance(Duration.ofMinutes(1));
        assertThat(fx.recorder.record(ent, "虚构钢铁甲", "U:11", "张三", PLATE, ScopeRequestEntry.EXPORT)).isTrue();
        fx.clock.advance(Duration.ofMinutes(1));
        assertThat(fx.recorder.record(ent, "虚构钢铁甲", "A:7", "拉取应用", PIPE, ScopeRequestEntry.PULL_API))
                .isTrue();
        fx.clock.advance(Duration.ofMinutes(1));
        assertThat(fx.recorder.record(other, "虚构钢铁乙", "U:21", "李四", "NO_SUCH", ScopeRequestEntry.QUERY_PLAN))
                .isTrue();
        assertThat(fx.notifications.of(NotifyEvent.OP_SECURITY_REVIEW_PENDING)).hasSize(5);
        assertThat(fx.notifications.of(NotifyEvent.OP_SECURITY_REVIEW_PENDING)).extracting(NotificationRequest::dedupKey)
                .doesNotHaveDuplicates();

        OutOfScopeView view = call(operator(FIRST_REVIEWER), fx.queries::outOfScopeRequests);
        assertThat(view.windowDays()).isEqualTo(7);
        // 最近的在前
        assertThat(view.items()).extracting(OutOfScopeItem::enterpriseId, OutOfScopeItem::account,
                OutOfScopeItem::categoryCode, OutOfScopeItem::entry, OutOfScopeItem::count).containsExactly(
                        tuple(other, "李四", "NO_SUCH", "保存的查询方案", 1L),
                        tuple(ent, "拉取应用", PIPE, "数据拉取接口", 1L),
                        tuple(ent, "张三", PLATE, "导出", 1L),
                        tuple(ent, "张三", PIPE, "页面查询", 1L),
                        tuple(ent, "张三", PIPE, "导出", 3L));
        assertThat(view.items().get(0).categoryName()).as("品类树里查不到的大类显示编码").isEqualTo("NO_SUCH");
        assertThat(view.items().get(1).categoryName()).isEqualTo("管材");
        assertThat(view.items().get(1).enterpriseName()).isEqualTo("虚构钢铁甲");
        assertThat(view.items().get(4).lastAt()).isEqualTo(fx.now().minusMinutes(4));

        Overview overview = overview();
        assertThat(overview.outOfScopeRequests()).isEqualTo(7);
        assertThat(overview.outOfScopeEnterprises()).isEqualTo(2);
    }

    @Test
    void 范围外请求_第二天再来又告警一次_窗口里的几天合到一起_窗口外的不算() {
        long ent = 9_634_111L;
        fx.recorder.record(ent, "虚构钢铁丙", "U:31", "王五", PIPE, ScopeRequestEntry.EXPORT);
        fx.recorder.record(ent, "虚构钢铁丙", "U:31", "王五", PIPE, ScopeRequestEntry.EXPORT);
        fx.clock.advance(Duration.ofDays(1));
        assertThat(fx.recorder.record(ent, "虚构钢铁丙", "U:31", "王五（已改名）", PIPE, ScopeRequestEntry.EXPORT))
                .as("新的一天的第一次").isTrue();
        assertThat(fx.notifications.of(NotifyEvent.OP_SECURITY_REVIEW_PENDING)).hasSize(2);

        OutOfScopeView view = call(operator(FIRST_REVIEWER), fx.queries::outOfScopeRequests);
        assertThat(view.items()).hasSize(1);
        assertThat(view.items().get(0).count()).isEqualTo(3);
        assertThat(view.items().get(0).lastAt()).isEqualTo(fx.now());
        assertThat(overview().outOfScopeRequests()).isEqualTo(3);

        // 近 7 天含今天：第一天的两次在第 7 天还算，第 8 天不算
        fx.clock.advance(Duration.ofDays(5));
        assertThat(call(operator(FIRST_REVIEWER), fx.queries::outOfScopeRequests).items().get(0).count()).isEqualTo(3);
        fx.clock.advance(Duration.ofDays(1));
        assertThat(call(operator(FIRST_REVIEWER), fx.queries::outOfScopeRequests).items().get(0).count()).isEqualTo(1);
        assertThat(overview().outOfScopeRequests()).isEqualTo(1);
        fx.clock.advance(Duration.ofDays(1));
        assertThat(call(operator(FIRST_REVIEWER), fx.queries::outOfScopeRequests).items()).isEmpty();
        assertThat(overview().outOfScopeRequests()).isZero();
        assertThat(overview().outOfScopeEnterprises()).isZero();

        // 窗口可以配
        fx.scopeProperties.setOutOfScopeWindowDays(30);
        assertThat(call(operator(FIRST_REVIEWER), fx.queries::outOfScopeRequests).items().get(0).count()).isEqualTo(3);
        assertThat(call(operator(FIRST_REVIEWER), fx.queries::outOfScopeRequests).windowDays()).isEqualTo(30);
    }

    @Test
    void 范围外请求_账号标识和大类编码不合格的不记_名称太长的截短() {
        long ent = 9_634_121L;
        assertThatThrownBy(() -> fx.recorder.record(ent, "甲", " ", "张三", PIPE, ScopeRequestEntry.PAGE))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> fx.recorder.record(ent, "甲", "U:" + "1".repeat(63), "张三", PIPE,
                ScopeRequestEntry.PAGE)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> fx.recorder.record(ent, "甲", "U:1", "张三", null, ScopeRequestEntry.PAGE))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> fx.recorder.record(ent, "甲", "U:1", "张三", "C".repeat(33), ScopeRequestEntry.PAGE))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> fx.recorder.record(ent, "甲", "U:1", "张三", PIPE, null))
                .isInstanceOf(NullPointerException.class);
        assertThat(call(operator(FIRST_REVIEWER), fx.queries::outOfScopeRequests).items()).isEmpty();
        assertThat(fx.notifications.published()).isEmpty();

        assertThat(fx.recorder.record(ent, "钢".repeat(260), "U:" + "1".repeat(62), "名".repeat(130), "C".repeat(32),
                ScopeRequestEntry.OTHER)).isTrue();
        OutOfScopeItem item = call(operator(FIRST_REVIEWER), fx.queries::outOfScopeRequests).items().get(0);
        assertThat(item.enterpriseName()).isEqualTo("钢".repeat(200));
        assertThat(item.account()).isEqualTo("名".repeat(100));
        assertThat(item.entry()).isEqualTo("其他");
        // 账号标识、大类编码再长，通知的幂等键也放得下
        assertThat(fx.notifications.of(NotifyEvent.OP_SECURITY_REVIEW_PENDING)).hasSize(1);
        assertThat(fx.notifications.of(NotifyEvent.OP_SECURITY_REVIEW_PENDING).get(0).dedupKey())
                .matches("scope-out-\\d{4}-\\d{2}-\\d{2}-9634121-[0-9a-f]{16}");
    }

    // ---------------------------------------------------------------- 监控：短期内反复增减

    @Test
    void 反复增减_同一家同一个大类已执行的增减合起来到两次才算_带上变更轨迹() {
        long ent = fx.approved(STEEL, PIPE);
        long quiet = fx.approved(STEEL, PIPE);
        long reduced = fx.reduce(ent, PIPE).change().changeId();
        fx.approve(reduced, fx.today());
        fx.approve(fx.reduce(quiet, PIPE).change().changeId(), fx.today());
        assertThat(frequent().items()).as("只减了一次").isEmpty();

        // 又申请加回来：还没有执行不算
        fx.clock.advance(Duration.ofDays(10));
        ChangeView add = fx.add(ent, PIPE);
        fx.passQualification(add);
        assertThat(frequent().items()).isEmpty();
        fx.approve(add.change().changeId(), null);
        assertThat(fx.scopeCodes(ent)).containsExactly(STEEL, PIPE);

        FrequentView view = frequent();
        assertThat(view.windowDays()).isEqualTo(90);
        assertThat(view.threshold()).isEqualTo(2);
        assertThat(view.items()).hasSize(1);
        FrequentItem item = view.items().get(0);
        assertThat(item.enterpriseId()).isEqualTo(ent);
        assertThat(item.enterpriseName()).isEqualTo(fx.qualification(ent).enterpriseName());
        assertThat(item.categoryCode()).isEqualTo(PIPE);
        assertThat(item.categoryName()).isEqualTo("管材");
        assertThat(item.steps()).extracting(ScopeChange::changeId).containsExactly(reduced, add.change().changeId());
        assertThat(item.steps()).extracting(ScopeChange::type).containsExactly(ScopeChangeType.REDUCE,
                ScopeChangeType.ADD);
        assertThat(item.steps()).extracting(ScopeChange::effectiveDate).containsExactly(fx.today().minusDays(10),
                fx.today());
        assertThat(item.exportFiles()).as("导出还没有做，没有来源").isNull();
        assertThat(overview().frequentChangeEnterprises()).isEqualTo(1);

        // 门槛可以配：要三次的话这家不算
        fx.scopeProperties.setFrequentThreshold(3);
        assertThat(frequent().items()).isEmpty();
        assertThat(overview().frequentChangeEnterprises()).isZero();
        fx.scopeProperties.setFrequentThreshold(2);

        // 近 90 天含今天、按生效日：第一次减少在第 90 天还算，第 91 天窗口里只剩一次
        fx.clock.advance(Duration.ofDays(79));
        assertThat(frequent().items()).hasSize(1);
        fx.clock.advance(Duration.ofDays(1));
        assertThat(frequent().items()).isEmpty();
        assertThat(overview().frequentChangeEnterprises()).isZero();
    }

    @Test
    void 反复增减_不同大类各算各的_一张变更单带几个大类的每个大类都算一步() {
        long ent = fx.approved(STEEL, PIPE, PLATE);
        long both = fx.reduce(ent, PIPE, PLATE).change().changeId();
        fx.approve(both, fx.today());
        ChangeView add = fx.add(ent, PLATE);
        fx.passQualification(add);
        fx.approve(add.change().changeId(), null);

        List<FrequentItem> items = frequent().items();
        assertThat(items).extracting(FrequentItem::categoryCode).as("管材只减了一次").containsExactly(PLATE);
        assertThat(items.get(0).steps()).extracting(ScopeChange::changeId).containsExactly(both,
                add.change().changeId());
    }

    // ---------------------------------------------------------------- 监控：品类有效池不足

    @Test
    void 品类有效池不足_没有来源时如实说没有_有来源时带上大类名称_指标卡数购买主体() {
        LowPoolView none = call(operator(FIRST_REVIEWER), fx.queries::lowPools);
        assertThat(none.available()).isFalse();
        assertThat(none.items()).isEmpty();

        List<LowPool> low = List.of(new LowPool(9001, "虚构钢铁甲", STEEL, 18, 3, 2, 40),
                new LowPool(9001, "虚构钢铁甲", "NO_SUCH", 18, 0, 5, 0),
                new LowPool(9002, "虚构钢铁乙", PIPE, 30, 4, 1, 12));
        fx.pools.set(pool(Map.of(), low));
        LowPoolView view = call(operator(FIRST_REVIEWER), fx.queries::lowPools);
        assertThat(view.available()).isTrue();
        assertThat(view.items()).extracting(item -> item.pool()).containsExactlyElementsOf(low);
        assertThat(view.items()).extracting(item -> item.categoryName()).containsExactly("建筑钢材", "NO_SUCH", "管材");
        Overview overview = overview();
        assertThat(overview.lowPoolAvailable()).isTrue();
        assertThat(overview.lowPoolBuyers()).isEqualTo(2);

        // 有来源、一项都没有：是 0，不是“没有来源”
        fx.pools.set(pool(Map.of(), List.of()));
        assertThat(overview().lowPoolBuyers()).isZero();
        assertThat(call(operator(FIRST_REVIEWER), fx.queries::lowPools).available()).isTrue();
    }

    // ---------------------------------------------------------------- 权限

    @Test
    void 权限_安全审计员看得到_厂家和没有这项功能的平台角色看不到() {
        as(platform(601, Role.OP_AUDITOR), () -> {
            fx.queries.overview();
            fx.queries.buyerScopes(null, 10);
            fx.queries.outOfScopeRequests();
            fx.queries.frequentChanges();
            fx.queries.lowPools();
        });
        for (var user : List.of(upstreamAdmin(9_634_131L), platform(602, Role.OP_MASTER))) {
            as(user, () -> {
                assertError(fx.queries::overview, CommonErrorCode.FORBIDDEN);
                assertError(() -> fx.queries.buyerScopes(null, 10), CommonErrorCode.FORBIDDEN);
                assertError(fx.queries::outOfScopeRequests, CommonErrorCode.FORBIDDEN);
                assertError(fx.queries::frequentChanges, CommonErrorCode.FORBIDDEN);
                assertError(fx.queries::lowPools, CommonErrorCode.FORBIDDEN);
            });
        }
    }

    // ---------------------------------------------------------------- 小工具

    private Overview overview() {
        return call(operator(FIRST_REVIEWER), fx.queries::overview);
    }

    private FrequentView frequent() {
        return call(operator(FIRST_REVIEWER), fx.queries::frequentChanges);
    }

    /** 把列表一页一页翻完，找出这个购买主体的那一项。 */
    private BuyerScope scopeOf(long buyerId) {
        String cursor = null;
        do {
            String at = cursor;
            KeysetPage<BuyerScope> page = call(operator(FIRST_REVIEWER),
                    () -> fx.queries.buyerScopes(at, ScopeChangeQueries.MAX_PAGE_SIZE));
            for (BuyerScope scope : page.items()) {
                if (scope.buyerId() == buyerId) {
                    return scope;
                }
            }
            cursor = page.nextCursor();
        } while (cursor != null);
        throw new AssertionError("列表里没有购买主体 " + buyerId);
    }

    private RegisteredCategory registered(long enterpriseId, String code) {
        return fx.qualifications.categoriesOf(fx.qualification(enterpriseId).qualificationId()).stream()
                .filter(row -> row.categoryCode().equals(code)).findFirst().orElseThrow();
    }

    /** 数据池的替身。 */
    private static CategoryPoolLookup pool(Map<Long, PoolSize> sizes, List<LowPool> low) {
        return new CategoryPoolLookup() {
            @Override
            public boolean available() {
                return true;
            }

            @Override
            public Map<Long, PoolSize> poolsOf(Collection<Long> buyerIds) {
                return sizes.entrySet().stream().filter(entry -> buyerIds.contains(entry.getKey()))
                        .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
            }

            @Override
            public List<LowPool> lowPools(int limit) {
                return low.stream().limit(limit).toList();
            }
        };
    }
}
