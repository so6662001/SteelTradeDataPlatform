package com.sdp.params.disclosure;

import static com.sdp.params.ParamTestKit.AUDITOR;
import static com.sdp.params.ParamTestKit.SUPER;
import static com.sdp.params.disclosure.DisclosureTestKit.DISABLED;
import static com.sdp.params.disclosure.DisclosureTestKit.HOT_ROLLED_COIL;
import static com.sdp.params.disclosure.DisclosureTestKit.PIPE;
import static com.sdp.params.disclosure.DisclosureTestKit.STAINLESS_STEEL;
import static com.sdp.params.disclosure.DisclosureTestKit.json;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sdp.common.audit.AuditAction;
import com.sdp.common.audit.AuditOutcome;
import com.sdp.common.context.CurrentUser;
import com.sdp.common.params.ChangeDirection;
import com.sdp.common.params.ParamErrorCode;
import com.sdp.common.params.PlatformParams;
import com.sdp.common.params.disclosure.CategoryDisclosureGranularity;
import com.sdp.common.params.disclosure.DisclosureGranularitySnapshot;
import com.sdp.common.params.disclosure.DisclosureWholePeriod;
import com.sdp.params.ParamChange;
import com.sdp.params.ParamChangeImpact;
import com.sdp.params.ParamChangeService.Scope;
import com.sdp.params.ParamChangeStatus;
import com.sdp.params.ParamTestKit;
import com.sdp.params.ParamViews.ChangeView;
import com.sdp.testsupport.audit.InMemoryAuditLogger;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * T-M4-25（业务方 2026-12-03 确认的三点）：全平台默认值改粗的变更生效时，已单独设、比新默认值更细的大类
 * 随新默认值一起变粗，仍算“单独设”；默认值再改细它们不跟；受影响的大类在提交时算出来存进变更单；
 * 提交到生效之间大类的设置又变了的，按生效那一刻的实际情况改。
 */
class DisclosureWholePeriodFollowUpTest {

    private static final String CODE = DisclosureGranularityChangeType.CODE;
    private static final String DEFAULT = "disclosure.wholePeriod";

    private final DisclosureTestKit d = new DisclosureTestKit();
    private final ParamTestKit kit = d.kit;
    private final CachedDisclosureGranularityReader reader = new CachedDisclosureGranularityReader(d.granularity,
            d.paramReader, kit.paramClock, Duration.ZERO);

    // ---------------------------------------------------------------- 生效时一起变粗，再改细不跟

    @Test
    void 默认值由旬改月_单独设为旬的大类生效后是单独设月_默认值再改回旬它仍是单独设月() {
        ownTenDay(HOT_ROLLED_COIL);
        assertThat(own(HOT_ROLLED_COIL)).isEqualTo(DisclosureWholePeriod.TEN_DAY);
        int versionBefore = current(HOT_ROLLED_COIL).versionNo();

        ChangeView toMonth = approveDefaultNow("MONTH");

        // 仍算单独设，值是月；多了一个版本，带着它变粗的是默认值的那条变更；原来的旬留在上一个版本里
        CategoryDisclosureGranularity coarsened = current(HOT_ROLLED_COIL);
        assertThat(coarsened.granularity().wholePeriodSet()).isTrue();
        assertThat(coarsened.granularity().wholePeriod()).isEqualTo(DisclosureWholePeriod.MONTH);
        assertThat(coarsened.versionNo()).isEqualTo(versionBefore + 1);
        assertThat(coarsened.changeId()).isEqualTo(toMonth.change().changeId());
        assertThat(d.granularity.version(HOT_ROLLED_COIL, versionBefore).orElseThrow().granularity().wholePeriod())
                .isEqualTo(DisclosureWholePeriod.TEN_DAY);
        // 别的四项原样
        assertThat(coarsened.granularity()).isEqualTo(
                DisclosureTestKit.value("CITY", "DAY", "SPEC_BAND", "NATIONAL", "MONTH"));
        // 参数中心记的“此刻生效的内容”也是变粗后的：下一条大类变更的“变更前”从它来
        assertThat(d.ruleStore.find(CODE, HOT_ROLLED_COIL).orElseThrow().value())
                .isEqualTo(json("CITY", "DAY", "SPEC_BAND", "NATIONAL", "MONTH"));
        assertThat(d.ruleStore.find(CODE, HOT_ROLLED_COIL).orElseThrow().versionNo()).isEqualTo(versionBefore + 1);
        // 本来就不比月细的大类不动
        assertThat(current(PIPE).versionNo()).isZero();
        assertThat(current(STAINLESS_STEEL).versionNo()).isZero();

        // 默认值再由月改回旬：放宽类，至少提前 7 天；生效以后这个大类不跟着变细
        ChangeView back = kit.as(AUDITOR, () -> kit.service.submit(
                kit.platform(DEFAULT, "TEN_DAY", kit.now().plusDays(7), null)));
        assertThat(back.change().direction()).isEqualTo(ChangeDirection.LOOSEN);
        assertThat(ParamChangeImpact.parse(back.change().impact()).items()).isEmpty();
        kit.as(SUPER, () -> kit.service.approve(back.change().changeId(), "同意"));
        kit.clock.advance(Duration.ofDays(7));
        assertThat(kit.activator.activateDue()).isEqualTo(1);

        DisclosureGranularitySnapshot snapshot = reader.snapshot();
        assertThat(snapshot.defaultWholePeriod()).isEqualTo(DisclosureWholePeriod.TEN_DAY);
        assertThat(current(HOT_ROLLED_COIL).granularity().wholePeriod()).isEqualTo(DisclosureWholePeriod.MONTH);
        assertThat(current(HOT_ROLLED_COIL).versionNo()).isEqualTo(versionBefore + 1);
        assertThat(snapshot.effective(HOT_ROLLED_COIL).wholePeriod()).isEqualTo(DisclosureWholePeriod.MONTH);
        assertThat(DisclosureWholePeriods.basis(snapshot, HOT_ROLLED_COIL)).isEqualTo(DisclosureWholePeriods.Basis.OWN);

        // 要变细得另提这个大类自己的变更单：放宽类，复核通过后即生效不行，至少提前 7 天
        String ownTenDay = json("CITY", "DAY", "SPEC_BAND", "NATIONAL", "TEN_DAY");
        assertThat(d.type.direction(HOT_ROLLED_COIL, d.ruleStore.find(CODE, HOT_ROLLED_COIL).orElseThrow().value(),
                ownTenDay)).isEqualTo(ChangeDirection.LOOSEN);
        kit.rejected(AUDITOR, () -> kit.service.submit(d.now(HOT_ROLLED_COIL, ownTenDay)),
                ParamErrorCode.EFFECTIVE_TIME_INVALID);
        ChangeView finer = kit.as(AUDITOR, () -> kit.service.submit(
                d.at(HOT_ROLLED_COIL, ownTenDay, kit.now().plusDays(7), null)));
        assertThat(finer.change().direction()).isEqualTo(ChangeDirection.LOOSEN);
        assertThat(finer.change().announceDays()).isEqualTo(7);
        assertThat(finer.change().beforeValue()).isEqualTo(json("CITY", "DAY", "SPEC_BAND", "NATIONAL", "MONTH"));
    }

    @Test
    void 变粗时不把大类改回不单独设_没有单独设的大类不动_只跟默认值() {
        ownTenDay(HOT_ROLLED_COIL);
        d.categories.put("T_M4_25_FOLLOW", "T-M4-25 跟默认值的大类", true, 4);
        d.granularity.seed("T_M4_25_FOLLOW", DisclosureTestKit.value("CITY", "DAY", "SPEC_BAND", "NATIONAL", null));

        approveDefaultNow("YEAR");

        for (String category : List.of(HOT_ROLLED_COIL, PIPE, STAINLESS_STEEL, DISABLED)) {
            assertThat(current(category).granularity().wholePeriodSet()).as(category).isTrue();
            assertThat(own(category)).as(category).isEqualTo(DisclosureWholePeriod.YEAR);
        }
        assertThat(current("T_M4_25_FOLLOW").granularity().wholePeriodSet()).isFalse();
        assertThat(current("T_M4_25_FOLLOW").versionNo()).isZero();
        assertThat(reader.snapshot().effective("T_M4_25_FOLLOW").wholePeriod()).isEqualTo(DisclosureWholePeriod.YEAR);
    }

    @Test
    void 生效那一刻不出更细的数_默认值生效后读到的各大类实际执行的都不比新默认值细() {
        ownTenDay(HOT_ROLLED_COIL);
        ChangeView submitted = kit.as(AUDITOR, () -> kit.service.submit(kit.platformNow(DEFAULT, "QUARTER")));
        // 待复核时还按原来的
        assertThat(reader.snapshot().effective(HOT_ROLLED_COIL).wholePeriod()).isEqualTo(DisclosureWholePeriod.TEN_DAY);

        kit.as(SUPER, () -> kit.service.approve(submitted.change().changeId(), "同意"));

        DisclosureGranularitySnapshot snapshot = reader.snapshot();
        for (CategoryDisclosureGranularity row : snapshot.all()) {
            assertThat(snapshot.effective(row.categoryCode()).wholePeriod().finerThan(DisclosureWholePeriod.QUARTER))
                    .as(row.categoryCode()).isFalse();
            assertThat(row.granularity().wholePeriodFinerThan(DisclosureWholePeriod.QUARTER))
                    .as(row.categoryCode()).isFalse();
        }
    }

    @Test
    void 就算有大类单独设的值还比默认值细_实际执行的也取更粗的() {
        // 摆出“默认值已经是季、这个大类单独设的还是月”的局面（不走流程直接改默认值，所以没有跟着变粗）
        d.defaultWholePeriod("QUARTER");

        DisclosureGranularitySnapshot snapshot = reader.snapshot();
        assertThat(snapshot.configured(PIPE).granularity().wholePeriod()).isEqualTo(DisclosureWholePeriod.MONTH);
        assertThat(snapshot.effective(PIPE).wholePeriod()).isEqualTo(DisclosureWholePeriod.QUARTER);
        assertThat(DisclosureWholePeriods.basis(snapshot, PIPE))
                .isEqualTo(DisclosureWholePeriods.Basis.DEFAULT_OVER_OWN);
    }

    // ---------------------------------------------------------------- 变更单里的受影响清单

    @Test
    void 提交默认值变更时算出受影响的大类存进变更单_待复核待生效变更历史里都带着() {
        ownTenDay(HOT_ROLLED_COIL);
        LocalDateTime effectiveAt = kit.now().plusDays(3);

        ChangeView submitted = kit.as(AUDITOR, () -> kit.service.submit(
                kit.platform(DEFAULT, "QUARTER", effectiveAt, null)));

        List<ParamChangeImpact.Item> expected = List.of(
                new ParamChangeImpact.Item(HOT_ROLLED_COIL, "热轧板卷", "TEN_DAY", "旬", "QUARTER", "季"),
                new ParamChangeImpact.Item(PIPE, "管材", "MONTH", "月", "QUARTER", "季"),
                new ParamChangeImpact.Item(STAINLESS_STEEL, "不锈钢", "MONTH", "月", "QUARTER", "季"),
                new ParamChangeImpact.Item(DISABLED, "T-M4-03 停用的大类", "MONTH", "月", "QUARTER", "季"));
        // 待复核
        assertThat(submitted.change().status()).isEqualTo(ParamChangeStatus.IN_REVIEW);
        assertThat(impactOf(submitted.change())).containsExactlyElementsOf(expected);
        assertThat(impactOf(listed(Scope.TO_REVIEW, SUPER, ParamChangeStatus.IN_REVIEW)))
                .containsExactlyElementsOf(expected);
        // 提交时只算不写
        assertThat(own(HOT_ROLLED_COIL)).isEqualTo(DisclosureWholePeriod.TEN_DAY);
        assertThat(own(PIPE)).isEqualTo(DisclosureWholePeriod.MONTH);

        // 待生效
        ChangeView approved = kit.as(SUPER, () -> kit.service.approve(submitted.change().changeId(), "同意"));
        assertThat(approved.change().status()).isEqualTo(ParamChangeStatus.PENDING_EFFECTIVE);
        assertThat(impactOf(approved.change())).containsExactlyElementsOf(expected);
        assertThat(impactOf(listed(Scope.ALL, AUDITOR, ParamChangeStatus.PENDING_EFFECTIVE)))
                .containsExactlyElementsOf(expected);
        assertThat(impactOf(kit.as(AUDITOR, () -> kit.service.object(PlatformParams.CHANGE_TYPE, DEFAULT))
                .inFlight().change())).containsExactlyElementsOf(expected);
        assertThat(own(PIPE)).isEqualTo(DisclosureWholePeriod.MONTH);

        // 变更历史
        kit.clock.set(effectiveAt);
        assertThat(kit.activator.activateDue()).isEqualTo(1);
        assertThat(impactOf(listed(Scope.ALL, AUDITOR, ParamChangeStatus.EFFECTIVE)))
                .containsExactlyElementsOf(expected);
        assertThat(impactOf(kit.as(AUDITOR, () -> kit.service.versions(PlatformParams.CHANGE_TYPE, DEFAULT))
                .get(0).change())).containsExactlyElementsOf(expected);
        assertThat(impactOf(kit.as(AUDITOR, () -> kit.service.get(submitted.change().changeId())).change()))
                .containsExactlyElementsOf(expected);
        for (String category : List.of(HOT_ROLLED_COIL, PIPE, STAINLESS_STEEL, DISABLED)) {
            assertThat(own(category)).as(category).isEqualTo(DisclosureWholePeriod.QUARTER);
        }
    }

    @Test
    void 没有受影响的大类时清单是空的_不是没有_别的参数和大类自己的变更没有影响说明() {
        // 各大类单独设的都不比月细
        ChangeView toMonth = kit.as(AUDITOR, () -> kit.service.submit(kit.platformNow(DEFAULT, "MONTH")));
        assertThat(toMonth.change().impact()).isEqualTo("{\"items\":[]}");
        assertThat(ParamChangeImpact.parse(toMonth.change().impact()).items()).isEmpty();
        kit.as(SUPER, () -> kit.service.approve(toMonth.change().changeId(), "同意"));
        assertThat(d.granularity.findAll()).extracting(CategoryDisclosureGranularity::versionNo).containsOnly(0);

        kit.withBackfillBatchHeadroom();
        ChangeView other = kit.as(AUDITOR, () -> kit.service.submit(
                kit.platformNow(PlatformParams.DISCLOSURE_K.code(), "6")));
        assertThat(other.change().impact()).isNull();
        ChangeView category = kit.as(AUDITOR, () -> kit.service.submit(
                d.now(PIPE, json("CITY", "DAY", "SPEC_BAND", "NATIONAL", "QUARTER"))));
        assertThat(category.change().impact()).isNull();
    }

    // ---------------------------------------------------------------- 提交到生效之间又变了：按生效那一刻的

    @Test
    void 提交以后才单独设得更细的大类也一起变粗_提交以后自己改粗了的不再动_实际改了哪些记审计() {
        LocalDateTime effectiveAt = kit.now().plusDays(3);
        ChangeView submitted = kit.as(AUDITOR, () -> kit.service.submit(
                kit.platform(DEFAULT, "QUARTER", effectiveAt, null)));
        kit.as(SUPER, () -> kit.service.approve(submitted.change().changeId(), "同意"));
        assertThat(ParamChangeImpact.parse(submitted.change().impact()).objectKeys())
                .containsExactly(PIPE, STAINLESS_STEEL, DISABLED);

        // 提交以后：热轧板卷单独设了旬（清单里没有它）；管材自己改粗到年（清单里有它）
        ownTenDay(HOT_ROLLED_COIL);
        ChangeView pipe = kit.as(AUDITOR, () -> kit.service.submit(
                d.now(PIPE, json("CITY", "DAY", "SPEC_BAND", "NATIONAL", "YEAR"))));
        kit.as(SUPER, () -> kit.service.approve(pipe.change().changeId(), "同意"));
        int pipeVersion = current(PIPE).versionNo();
        kit.audit.clear();

        kit.clock.set(effectiveAt);
        assertThat(kit.activator.activateDue()).isEqualTo(1);

        assertThat(own(HOT_ROLLED_COIL)).isEqualTo(DisclosureWholePeriod.QUARTER);
        assertThat(own(STAINLESS_STEEL)).isEqualTo(DisclosureWholePeriod.QUARTER);
        assertThat(own(DISABLED)).isEqualTo(DisclosureWholePeriod.QUARTER);
        assertThat(own(PIPE)).isEqualTo(DisclosureWholePeriod.YEAR);
        assertThat(current(PIPE).versionNo()).isEqualTo(pipeVersion);
        // 变更单上的清单还是提交时算的那一份，不回头改
        assertThat(ParamChangeImpact.parse(kit.changes.find(submitted.change().changeId()).orElseThrow().impact())
                .objectKeys()).containsExactly(PIPE, STAINLESS_STEEL, DISABLED);

        // 审计：每个实际变粗的大类一条（对象是这个大类，编号是默认值那条变更的）。默认值生效的那一条里还记着实际改了哪几个
        // （followUpCount、followUpObjects），那是生效的事务里补进去的，内存里的审计不记补充的内容，在接口测试里看
        List<InMemoryAuditLogger.Row> rows = kit.audit.rows().stream()
                .filter(row -> row.outcome() == AuditOutcome.SUCCESS).toList();
        assertThat(rows.stream().filter(row -> CODE.equals(row.event().objectType()))
                .map(row -> row.event().objectId())).containsExactlyInAnyOrder(HOT_ROLLED_COIL, STAINLESS_STEEL,
                        DISABLED);
        InMemoryAuditLogger.Row hotRolled = rows.stream()
                .filter(row -> HOT_ROLLED_COIL.equals(row.event().objectId())).findFirst().orElseThrow();
        assertThat(hotRolled.event().action()).isEqualTo(AuditAction.PARAM_CHANGE);
        assertThat(hotRolled.event().refNo()).isEqualTo(submitted.change().changeNo());
        assertThat(hotRolled.event().summary()).contains("随全平台默认值变粗", "热轧板卷", "由旬改成季");
        assertThat(hotRolled.event().before().asMap().get("content")).contains("\"wholePeriod\":\"TEN_DAY\"");
        assertThat(hotRolled.event().after().asMap().get("content")).contains("\"wholePeriod\":\"QUARTER\"");
        InMemoryAuditLogger.Row activation = rows.stream()
                .filter(row -> DEFAULT.equals(row.event().objectId())).findFirst().orElseThrow();
        assertThat(activation.event().after().asMap()).containsEntry("impactCount", "3")
                .containsEntry("impactObjects", PIPE + "," + STAINLESS_STEEL + "," + DISABLED);
    }

    @Test
    void 默认值改粗以前复核通过_改粗以后才生效的大类变更_带着的更细的值生效后紧接着按默认值变粗() {
        // 热轧板卷：地区收粗、整周期单独设旬，三天后生效（收紧类，关闭公告）
        String lateValue = json("PROVINCE", "DAY", "SPEC_BAND", "NATIONAL", "TEN_DAY");
        LocalDateTime effectiveAt = kit.now().plusDays(3);
        ChangeView late = kit.as(AUDITOR, () -> kit.service.submit(d.at(HOT_ROLLED_COIL, lateValue, effectiveAt, null)));
        kit.as(SUPER, () -> kit.service.approve(late.change().changeId(), "同意"));
        // 这期间默认值改粗到月并生效：热轧板卷现在没有单独设，不在受影响的里面
        ChangeView toMonth = approveDefaultNow("MONTH");
        assertThat(ParamChangeImpact.parse(toMonth.change().impact()).items()).isEmpty();
        assertThat(current(HOT_ROLLED_COIL).versionNo()).isZero();
        kit.audit.clear();

        kit.clock.set(effectiveAt);
        assertThat(kit.activator.activateDue()).isEqualTo(1);

        // 版本 1 是变更单上写的（旬），版本 2 是紧接着变粗的（月）；现行的是版本 2
        assertThat(d.granularity.version(HOT_ROLLED_COIL, 1).orElseThrow().granularity().wholePeriod())
                .isEqualTo(DisclosureWholePeriod.TEN_DAY);
        CategoryDisclosureGranularity now = current(HOT_ROLLED_COIL);
        assertThat(now.versionNo()).isEqualTo(2);
        assertThat(now.granularity()).isEqualTo(DisclosureTestKit.value("PROVINCE", "DAY", "SPEC_BAND", "NATIONAL",
                "MONTH"));
        assertThat(now.changeId()).isEqualTo(late.change().changeId());
        assertThat(d.ruleStore.find(CODE, HOT_ROLLED_COIL).orElseThrow().versionNo()).isEqualTo(2);
        assertThat(reader.snapshot().effective(HOT_ROLLED_COIL).wholePeriod()).isEqualTo(DisclosureWholePeriod.MONTH);
        assertThat(kit.changes.find(late.change().changeId()).orElseThrow().versionNo()).isEqualTo(1);
        InMemoryAuditLogger.Row row = kit.audit.rows().stream()
                .filter(r -> r.outcome() == AuditOutcome.SUCCESS && r.event().summary().contains("按默认值变粗"))
                .findFirst().orElseThrow();
        assertThat(row.event().objectId()).isEqualTo(HOT_ROLLED_COIL);
        assertThat(row.event().refNo()).isEqualTo(late.change().changeNo());

        // 下一条大类变更的版本号接着往下排
        kit.clock.advance(Duration.ofDays(1));
        ChangeView next = kit.as(AUDITOR, () -> kit.service.submit(
                d.now(HOT_ROLLED_COIL, json("PROVINCE", "DAY", "SPEC_BAND", "NATIONAL", "QUARTER"))));
        assertThat(next.change().beforeValue()).isEqualTo(json("PROVINCE", "DAY", "SPEC_BAND", "NATIONAL", "MONTH"));
        kit.as(SUPER, () -> kit.service.approve(next.change().changeId(), "同意"));
        assertThat(current(HOT_ROLLED_COIL).versionNo()).isEqualTo(3);
        assertThat(own(HOT_ROLLED_COIL)).isEqualTo(DisclosureWholePeriod.QUARTER);
    }

    @Test
    void 默认值改细或者不比各大类细时_生效不改任何大类() {
        approveDefaultNow("MONTH");
        ChangeView back = kit.as(AUDITOR, () -> kit.service.submit(
                kit.platform(DEFAULT, "TEN_DAY", kit.now().plusDays(7), null)));
        kit.as(SUPER, () -> kit.service.approve(back.change().changeId(), "同意"));
        kit.clock.advance(Duration.ofDays(7));
        assertThat(kit.activator.activateDue()).isEqualTo(1);

        assertThat(d.granularity.findAll()).extracting(CategoryDisclosureGranularity::versionNo).containsOnly(0);
        assertThat(own(PIPE)).isEqualTo(DisclosureWholePeriod.MONTH);
        assertThat(reader.snapshot().effective(PIPE).wholePeriod()).isEqualTo(DisclosureWholePeriod.MONTH);
        assertThat(reader.snapshot().effective(HOT_ROLLED_COIL).wholePeriod()).isEqualTo(DisclosureWholePeriod.TEN_DAY);
    }

    @Test
    void 影响说明的存法_写出来读回去一样_空白是没有_读不懂的报错() {
        ParamChangeImpact impact = new ParamChangeImpact(List.of(
                new ParamChangeImpact.Item("PIPE", "管材“带引号\"的”", "TEN_DAY", "旬", "MONTH", "月")));
        assertThat(ParamChangeImpact.parse(impact.toJson())).isEqualTo(impact);
        assertThat(ParamChangeImpact.parse(ParamChangeImpact.none().toJson()).items()).isEmpty();
        assertThat(ParamChangeImpact.parse(null)).isNull();
        assertThat(ParamChangeImpact.parse(" ")).isNull();
        assertThat(ParamChangeImpact.merge(null, null)).isNull();
        assertThat(ParamChangeImpact.merge(impact, null)).isSameAs(impact);
        assertThat(ParamChangeImpact.merge(impact, impact).items()).hasSize(2);
        for (String broken : List.of("{", "[]", "{\"items\":1}", "{\"items\":[{\"objectKey\":\"PIPE\"}]}")) {
            assertThatThrownBy(() -> ParamChangeImpact.parse(broken))
                    .as(broken).isInstanceOf(IllegalArgumentException.class);
        }
    }

    // ---------------------------------------------------------------- 工具

    /** 让这个大类单独设成旬（默认值是旬时这样改实际执行的不变，算收紧类，复核通过后即生效）。 */
    private void ownTenDay(String categoryCode) {
        CategoryDisclosureGranularity row = current(categoryCode);
        ChangeView submitted = kit.as(AUDITOR, () -> kit.service.submit(d.now(categoryCode,
                json(row.granularity().finestRegion().name(), row.granularity().finestTime().name(),
                        row.granularity().specLevel().name(), "NATIONAL", "TEN_DAY"))));
        kit.as(SUPER, () -> kit.service.approve(submitted.change().changeId(), "同意"));
    }

    private ChangeView approveDefaultNow(String value) {
        ChangeView submitted = kit.as(AUDITOR, () -> kit.service.submit(kit.platformNow(DEFAULT, value)));
        ChangeView approved = kit.as(SUPER, () -> kit.service.approve(submitted.change().changeId(), "同意"));
        assertThat(approved.change().status()).isEqualTo(ParamChangeStatus.EFFECTIVE);
        return approved;
    }

    private CategoryDisclosureGranularity current(String categoryCode) {
        return d.granularity.findAll().stream().filter(row -> row.categoryCode().equals(categoryCode)).findFirst()
                .orElseThrow();
    }

    private DisclosureWholePeriod own(String categoryCode) {
        return current(categoryCode).granularity().wholePeriod();
    }

    /** 列表里默认值的那一条变更。 */
    private ParamChange listed(Scope scope, CurrentUser user, ParamChangeStatus status) {
        return kit.as(user, () -> kit.service.list(scope, PlatformParams.CHANGE_TYPE, DEFAULT, status, null, 20))
                .items().stream().map(ChangeView::change).findFirst().orElseThrow();
    }

    private static List<ParamChangeImpact.Item> impactOf(ParamChange change) {
        return ParamChangeImpact.parse(change.impact()).items();
    }
}
