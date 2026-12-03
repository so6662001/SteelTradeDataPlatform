package com.sdp.params.disclosure;

import static com.sdp.params.ParamTestKit.AUDITOR;
import static com.sdp.params.ParamTestKit.AUDITOR_2;
import static com.sdp.params.ParamTestKit.OPERATOR;
import static com.sdp.params.ParamTestKit.SUPER;
import static com.sdp.params.ParamTestKit.UPSTREAM_ADMIN;
import static com.sdp.params.disclosure.DisclosureTestKit.COMMON;
import static com.sdp.params.disclosure.DisclosureTestKit.DISABLED;
import static com.sdp.params.disclosure.DisclosureTestKit.HOT_ROLLED;
import static com.sdp.params.disclosure.DisclosureTestKit.HOT_ROLLED_COIL;
import static com.sdp.params.disclosure.DisclosureTestKit.PIPE;
import static com.sdp.params.disclosure.DisclosureTestKit.STAINLESS_STEEL;
import static com.sdp.params.disclosure.DisclosureTestKit.UNCONFIGURED;
import static com.sdp.params.disclosure.DisclosureTestKit.json;
import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.common.audit.AuditAction;
import com.sdp.common.audit.AuditOutcome;
import com.sdp.common.auth.Feature;
import com.sdp.common.error.BizException;
import com.sdp.common.error.CommonErrorCode;
import com.sdp.common.params.ChangeAccess;
import com.sdp.common.params.ChangeDirection;
import com.sdp.common.params.EffectiveContent;
import com.sdp.common.params.ParamErrorCode;
import com.sdp.common.params.PlatformParams;
import com.sdp.common.params.disclosure.CategoryDisclosureGranularity;
import com.sdp.common.params.disclosure.DisclosureGranularity;
import com.sdp.common.params.event.ParamNotice;
import com.sdp.params.ParamChange;
import com.sdp.params.ParamChangeStatus;
import com.sdp.params.ParamTestKit;
import com.sdp.params.ParamViews.ChangeView;
import com.sdp.params.ParamViews.ObjectView;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * 分品类披露粒度走参数中心的提交、另一人复核、到时间生效、历史版本（存取都在内存里；连真库的见 persistence.biz 包里的 IT）。
 */
class DisclosureGranularityChangeTest {

    private static final String CODE = DisclosureGranularityChangeType.CODE;
    /** 热轧板卷收紧：品名以下从地级市、旬收到省、月。 */
    private static final String HOT_ROLLED_TIGHTER = json("CITY", "DAY", "SPEC_BAND", "PROVINCE", "MONTH");
    /** 管材放宽：整周期从月放到旬。 */
    private static final String PIPE_LOOSER = json("CITY", "DAY", "SPEC_BAND", "PROVINCE", "TEN_DAY");

    private final DisclosureTestKit d = new DisclosureTestKit();
    private final ParamTestKit kit = d.kit;

    private ChangeView submitAndApprove(String categoryCode, String value) {
        ChangeView submitted = kit.as(AUDITOR, () -> kit.service.submit(d.now(categoryCode, value)));
        return kit.as(SUPER, () -> kit.service.approve(submitted.change().changeId(), "同意"));
    }

    // ---------------------------------------------------------------- 登记

    @Test
    void 登记成了一种可复核的变更类型_一个大类一个对象_归防反推参数管_须复核_要公告() {
        assertThat(kit.registry.require(CODE)).isSameAs(d.type);
        assertThat(d.type.label()).isEqualTo("分品类披露粒度");
        assertThat(d.type.numberPrefix()).isEqualTo("DSG");
        assertThat(d.type.accesses()).containsExactly(ChangeAccess.of(Feature.OP_PRIVACY_PARAMS));
        assertThat(d.type.access(PIPE)).isEqualTo(ChangeAccess.of(Feature.OP_PRIVACY_PARAMS));
        assertThat(d.type.objectKeys()).containsExactlyInAnyOrder(HOT_ROLLED_COIL, PIPE, STAINLESS_STEEL, DISABLED,
                UNCONFIGURED);
        assertThat(d.type.objectName(PIPE)).isEqualTo("管材");
        assertThat(d.type.reviewRequired(PIPE)).isTrue();
        assertThat(d.type.announces(PIPE)).isTrue();
        assertThat(d.type.auditAction()).isEqualTo(AuditAction.PARAM_CHANGE);
        assertThat(d.type.auditValues()).isTrue();
    }

    @Test
    void 放宽和说不清方向的至少提前七天公告_收紧的可以不提前() {
        assertThat(d.type.minAnnounceDays(PIPE, ChangeDirection.LOOSEN))
                .isEqualTo(PlatformParams.LOOSEN_ANNOUNCE_MIN_DAYS).isEqualTo(7);
        assertThat(d.type.minAnnounceDays(PIPE, ChangeDirection.ADJUST)).isEqualTo(7);
        assertThat(d.type.minAnnounceDays(PIPE, ChangeDirection.TIGHTEN)).isZero();
    }

    @Test
    void 方向_有一项变细就算放宽_只变粗的是收紧_原来没有内容的说不清() {
        String before = json(COMMON);

        assertThat(d.type.direction(PIPE, before, PIPE_LOOSER)).isEqualTo(ChangeDirection.LOOSEN);
        assertThat(d.type.direction(PIPE, before, json("PROVINCE", "DAY", "SPEC_BAND", "PROVINCE", "MONTH")))
                .isEqualTo(ChangeDirection.TIGHTEN);
        assertThat(d.type.direction(PIPE, before, json("CITY", "DAY", "MATERIAL", "PROVINCE", "QUARTER")))
                .isEqualTo(ChangeDirection.TIGHTEN);
        // 整周期变细、规格层级变粗：按放宽
        assertThat(d.type.direction(PIPE, before, json("CITY", "DAY", "MATERIAL", "PROVINCE", "TEN_DAY")))
                .isEqualTo(ChangeDirection.LOOSEN);
        assertThat(d.type.direction(PIPE, null, PIPE_LOOSER)).isEqualTo(ChangeDirection.ADJUST);
        assertThat(d.type.direction(PIPE, "读不懂的旧内容", PIPE_LOOSER)).isEqualTo(ChangeDirection.ADJUST);
    }

    @Test
    void 没有生效过变更时的内容_是这个大类的起步值_表里没有的大类是最粗的一组() {
        assertThat(d.type.defaultValue(HOT_ROLLED_COIL)).contains(json(HOT_ROLLED));
        assertThat(d.type.defaultValue(PIPE)).contains(json(COMMON));
        assertThat(d.type.defaultValue(UNCONFIGURED)).contains(json(DisclosureGranularity.FALLBACK));
    }

    @Test
    void 内容整理成固定的写法_给人看的写法说得清五项() {
        assertThat(d.type.normalize(PIPE, " { \"wholePeriod\":\"MONTH\", \"finestRegion\":\"CITY\", \"finestTime\""
                + ":\"DAY\", \"specLevel\":\"SPEC_BAND\", \"subProductRegion\":\"PROVINCE\" } "))
                .isEqualTo(json(COMMON));
        assertThat(d.type.describe(PIPE, json(COMMON)))
                .isEqualTo("品名一级：地级市、日；规格层级：规格段；品名以下：省、整月");
        assertThat(d.type.describe(PIPE, "读不懂的内容")).isEqualTo("读不懂的内容");
    }

    @Test
    void 大类的名称在本进程里记几秒_没见过的编码现查一次() {
        long[] nanos = {0L};
        DisclosureGranularityChangeType type = new DisclosureGranularityChangeType(d.categories, d.granularity,
                d.paramReader, () -> nanos[0]);
        int before = d.categories.allCalls();

        assertThat(type.objectName(PIPE)).isEqualTo("管材");
        assertThat(type.objectName(HOT_ROLLED_COIL)).isEqualTo("热轧板卷");
        type.access(STAINLESS_STEEL);
        assertThat(d.categories.allCalls()).isEqualTo(before + 1);

        // 刚建的大类：记着的那一份里没有，现查
        d.categories.put("T_M4_03_JUST_ADDED", "T-M4-03 刚建的大类", true, 2);
        assertThat(type.objectName("T_M4_03_JUST_ADDED")).isEqualTo("T-M4-03 刚建的大类");
        assertThat(d.categories.allCalls()).isEqualTo(before + 2);

        // 过了有效期重新查
        nanos[0] = Duration.ofSeconds(6).toNanos();
        type.objectName(PIPE);
        assertThat(d.categories.allCalls()).isEqualTo(before + 3);
    }

    // ---------------------------------------------------------------- 提交

    @Test
    void 收紧的变更_提交后待复核_编号以DSG开头_方向是收紧_不用提前公告() {
        ChangeView view = kit.as(AUDITOR, () -> kit.service.submit(d.now(HOT_ROLLED_COIL, HOT_ROLLED_TIGHTER)));
        ParamChange change = view.change();

        assertThat(change.status()).isEqualTo(ParamChangeStatus.IN_REVIEW);
        assertThat(change.changeNo()).startsWith("DSG-");
        assertThat(change.paramType()).isEqualTo(CODE);
        assertThat(change.objectKey()).isEqualTo(HOT_ROLLED_COIL);
        assertThat(change.objectName()).isEqualTo("热轧板卷");
        assertThat(change.direction()).isEqualTo(ChangeDirection.TIGHTEN);
        assertThat(change.announceDays()).isZero();
        assertThat(change.reviewRequired()).isTrue();
        assertThat(change.beforeValue()).isEqualTo(json(HOT_ROLLED));
        assertThat(change.afterValue()).isEqualTo(HOT_ROLLED_TIGHTER);
        assertThat(change.beforeLabel()).isEqualTo("品名一级：地级市、日；规格层级：规格段；品名以下：地级市、整旬");
        assertThat(change.afterLabel()).isEqualTo("品名一级：地级市、日；规格层级：规格段；品名以下：省、整月");
        // 待复核的通知记在变更单上发给复核人
        assertThat(kit.notices).extracting(ParamNotice::kind).containsExactly(ParamNotice.Kind.REVIEW_PENDING);
        // 提交了还没有生效：现行的配置、读取入口都不变
        assertThat(d.granularity.findAll()).extracting(CategoryDisclosureGranularity::versionNo).containsOnly(0);
    }

    @Test
    void 放宽的变更_必须指定生效时间_至少提前七天公告() {
        // 复核通过后即生效：不行，放宽的要有公告期
        kit.rejected(AUDITOR, () -> kit.service.submit(d.now(PIPE, PIPE_LOOSER)),
                ParamErrorCode.EFFECTIVE_TIME_INVALID);
        // 公告天数填少了
        kit.rejected(AUDITOR, () -> kit.service.submit(d.at(PIPE, PIPE_LOOSER, kit.now().plusDays(7), 3)),
                ParamErrorCode.ANNOUNCE_DAYS_INSUFFICIENT);
        // 生效时间在公告期满之前
        kit.rejected(AUDITOR, () -> kit.service.submit(d.at(PIPE, PIPE_LOOSER, kit.now().plusDays(6), null)),
                ParamErrorCode.EFFECTIVE_TIME_INVALID);

        ChangeView view = kit.as(AUDITOR,
                () -> kit.service.submit(d.at(PIPE, PIPE_LOOSER, kit.now().plusDays(7), null)));

        assertThat(view.change().direction()).isEqualTo(ChangeDirection.LOOSEN);
        assertThat(view.change().announceDays()).isEqualTo(7);
    }

    @Test
    void 整周期配到日或周的_提交时拦住() {
        assertThat(kit.rejected(AUDITOR,
                () -> kit.service.submit(d.now(PIPE, json("CITY", "DAY", "SPEC_BAND", "PROVINCE", "DAY"))),
                DisclosureParamErrorCode.WHOLE_PERIOD_INVALID).getMessage()).contains("不能配到日");
        kit.rejected(AUDITOR,
                () -> kit.service.submit(d.now(PIPE, json("CITY", "DAY", "SPEC_BAND", "PROVINCE", "WEEK"))),
                DisclosureParamErrorCode.WHOLE_PERIOD_INVALID);
        kit.rejected(AUDITOR,
                () -> kit.service.submit(d.now(PIPE, json("PROVINCE", "DAY", "SPEC_BAND", "CITY", "MONTH"))),
                DisclosureParamErrorCode.SUB_PRODUCT_TOO_FINE);
        kit.rejected(AUDITOR, () -> kit.service.submit(d.now(PIPE, "不是 JSON")),
                DisclosureParamErrorCode.GRANULARITY_INVALID);
        assertThat(kit.audit.rows()).isEmpty();
    }

    @Test
    void 内容和现行的一样的不收_同一个大类同时只能有一条在途的变更_不同的大类互不影响() {
        kit.rejected(AUDITOR, () -> kit.service.submit(d.now(PIPE, json(COMMON))), ParamErrorCode.VALUE_UNCHANGED);

        kit.as(AUDITOR, () -> kit.service.submit(d.now(HOT_ROLLED_COIL, HOT_ROLLED_TIGHTER)));
        kit.rejected(SUPER, () -> kit.service.submit(
                d.now(HOT_ROLLED_COIL, json("PROVINCE", "DAY", "SPEC_BAND", "PROVINCE", "MONTH"))),
                ParamErrorCode.CHANGE_IN_FLIGHT);
        assertThat(kit.as(SUPER, () -> kit.service.submit(
                d.now(PIPE, json("PROVINCE", "DAY", "SPEC_BAND", "PROVINCE", "MONTH")))).change().status())
                .isEqualTo(ParamChangeStatus.IN_REVIEW);
    }

    @Test
    void 没有这个大类的不收_停用的大类不能调整() {
        kit.rejected(AUDITOR, () -> kit.service.submit(d.now("T_M4_03_NO_SUCH", json(COMMON))),
                ParamErrorCode.UNKNOWN_OBJECT);
        kit.rejected(AUDITOR, () -> kit.service.submit(
                d.now(DISABLED, json("PROVINCE", "DAY", "SPEC_BAND", "PROVINCE", "MONTH"))),
                DisclosureParamErrorCode.CATEGORY_DISABLED);
        assertThat(kit.audit.rows()).isEmpty();
    }

    @Test
    void 规格层级不能超出大类现在的标准化深度() {
        // 不锈钢现在只到品名（L2）：开放到材质、规格段都不行
        assertThat(kit.rejected(AUDITOR, () -> kit.service.submit(d.at(STAINLESS_STEEL,
                json("PROVINCE", "TEN_DAY", "MATERIAL", "PROVINCE", "MONTH"), kit.now().plusDays(7), 7)),
                DisclosureParamErrorCode.SPEC_LEVEL_BEYOND_DEPTH).getMessage()).contains("品名");
        kit.rejected(AUDITOR, () -> kit.service.submit(d.at(STAINLESS_STEEL,
                json("PROVINCE", "TEN_DAY", "SPEC_BAND", "PROVINCE", "MONTH"), kit.now().plusDays(7), 7)),
                DisclosureParamErrorCode.SPEC_LEVEL_BEYOND_DEPTH);
        // 新建的大类到材质（L3）：材质可以，规格段不行
        kit.rejected(AUDITOR, () -> kit.service.submit(d.at(UNCONFIGURED,
                json("PROVINCE", "TEN_DAY", "SPEC_BAND", "PROVINCE", "MONTH"), kit.now().plusDays(7), 7)),
                DisclosureParamErrorCode.SPEC_LEVEL_BEYOND_DEPTH);
        assertThat(kit.as(AUDITOR, () -> kit.service.submit(d.at(UNCONFIGURED,
                json("PROVINCE", "TEN_DAY", "MATERIAL", "PROVINCE", "MONTH"), kit.now().plusDays(7), 7)))
                .change().direction()).isEqualTo(ChangeDirection.LOOSEN);
    }

    @Test
    void 大类下面没有启用的品名时_规格层级只能到品名() {
        d.categories.put("T_M4_03_EMPTY", "T-M4-03 没有品名的大类", true, null);

        kit.rejected(AUDITOR, () -> kit.service.submit(d.at("T_M4_03_EMPTY",
                json("PROVINCE", "TEN_DAY", "MATERIAL", "PROVINCE", "MONTH"), kit.now().plusDays(7), 7)),
                DisclosureParamErrorCode.SPEC_LEVEL_BEYOND_DEPTH);
        assertThat(kit.as(AUDITOR, () -> kit.service.submit(d.now("T_M4_03_EMPTY",
                json("PROVINCE", "MONTH", "PRODUCT", "PROVINCE", "MONTH")))).change().direction())
                .isEqualTo(ChangeDirection.TIGHTEN);
    }

    @Test
    void 不能比全平台的最细地区和时间粒度更细() {
        // 全平台的最细地区粒度收到省、最细时间粒度收到周以后
        LocalDateTime now = kit.now();
        d.platformStore.put(new EffectiveContent(PlatformParams.CHANGE_TYPE, "disclosure.finestRegion", 1,
                "PROVINCE", now, 1L), now);

        // 大类的最细地区还写着地级市的，哪怕这次只是收紧别的项，也不收
        assertThat(kit.rejected(AUDITOR, () -> kit.service.submit(
                d.now(PIPE, json("CITY", "DAY", "SPEC_BAND", "PROVINCE", "QUARTER"))),
                DisclosureParamErrorCode.FINER_THAN_GLOBAL).getMessage()).contains("地区");
        assertThat(kit.as(AUDITOR, () -> kit.service.submit(
                d.now(PIPE, json("PROVINCE", "DAY", "SPEC_BAND", "PROVINCE", "QUARTER")))).change().status())
                .isEqualTo(ParamChangeStatus.IN_REVIEW);

        d.platformStore.put(new EffectiveContent(PlatformParams.CHANGE_TYPE, "disclosure.finestTime", 1,
                "WEEK", now, 2L), now);
        assertThat(kit.rejected(AUDITOR, () -> kit.service.submit(
                d.now(HOT_ROLLED_COIL, json("PROVINCE", "DAY", "SPEC_BAND", "PROVINCE", "MONTH"))),
                DisclosureParamErrorCode.FINER_THAN_GLOBAL).getMessage()).contains("时间");
        assertThat(kit.as(AUDITOR, () -> kit.service.submit(
                d.now(HOT_ROLLED_COIL, json("PROVINCE", "WEEK", "SPEC_BAND", "PROVINCE", "MONTH")))).change()
                .status()).isEqualTo(ParamChangeStatus.IN_REVIEW);
    }

    @Test
    void 全平台的最细时间粒度是日T加3时_大类可以到日() {
        LocalDateTime now = kit.now();
        d.platformStore.put(new EffectiveContent(PlatformParams.CHANGE_TYPE, "disclosure.finestTime", 1,
                "DAY_T3", now, 1L), now);

        assertThat(kit.as(AUDITOR, () -> kit.service.submit(d.now(HOT_ROLLED_COIL, HOT_ROLLED_TIGHTER))).change()
                .status()).isEqualTo(ParamChangeStatus.IN_REVIEW);
    }

    // ---------------------------------------------------------------- 权限和复核

    @Test
    void 只有防反推参数的操作权限的人能提交_运营只能看_别的端的人不行() {
        kit.rejected(OPERATOR, () -> kit.service.submit(d.now(HOT_ROLLED_COIL, HOT_ROLLED_TIGHTER)),
                CommonErrorCode.FORBIDDEN);
        kit.rejected(UPSTREAM_ADMIN, () -> kit.service.submit(d.now(HOT_ROLLED_COIL, HOT_ROLLED_TIGHTER)),
                CommonErrorCode.FORBIDDEN);
        assertThat(kit.as(OPERATOR, () -> kit.service.object(CODE, HOT_ROLLED_COIL)).value())
                .isEqualTo(json(HOT_ROLLED));
    }

    @Test
    void 提交人不能复核自己提交的_换一个人才行() {
        ChangeView submitted = kit.as(AUDITOR,
                () -> kit.service.submit(d.now(HOT_ROLLED_COIL, HOT_ROLLED_TIGHTER)));
        long changeId = submitted.change().changeId();

        kit.rejected(AUDITOR, () -> kit.service.approve(changeId, "自己复核"), ParamErrorCode.SELF_REVIEW_FORBIDDEN);
        kit.rejected(AUDITOR, () -> kit.service.reject(changeId, "自己驳回"), ParamErrorCode.SELF_REVIEW_FORBIDDEN);
        kit.rejected(OPERATOR, () -> kit.service.approve(changeId, "没有权限"), CommonErrorCode.FORBIDDEN);

        assertThat(kit.as(AUDITOR_2, () -> kit.service.approve(changeId, "同意")).change().status())
                .isEqualTo(ParamChangeStatus.EFFECTIVE);
    }

    @Test
    void 复核时再查一遍_提交以后大类被停用或者标准化深度降了的_通不过() {
        ChangeView first = kit.as(AUDITOR, () -> kit.service.submit(d.now(HOT_ROLLED_COIL, HOT_ROLLED_TIGHTER)));
        d.categories.put(HOT_ROLLED_COIL, "热轧板卷", false, 4);
        kit.rejected(SUPER, () -> kit.service.approve(first.change().changeId(), "同意"),
                DisclosureParamErrorCode.CATEGORY_DISABLED);

        ChangeView second = kit.as(AUDITOR, () -> kit.service.submit(
                d.now(PIPE, json("CITY", "DAY", "SPEC_BAND", "PROVINCE", "QUARTER"))));
        d.categories.put(PIPE, "管材", true, 3);
        kit.rejected(SUPER, () -> kit.service.approve(second.change().changeId(), "同意"),
                DisclosureParamErrorCode.SPEC_LEVEL_BEYOND_DEPTH);

        // 通不过的只能驳回或撤回，现行的配置不变
        kit.as(SUPER, () -> kit.service.reject(second.change().changeId(), "深度已经降了，请重新提交"));
        kit.as(AUDITOR, () -> kit.service.withdraw(first.change().changeId()));
        assertThat(d.granularity.findAll()).extracting(CategoryDisclosureGranularity::versionNo).containsOnly(0);
    }

    // ---------------------------------------------------------------- 生效和版本

    @Test
    void 收紧的变更_复核通过后即生效_现行表和版本表同时换成新的一版() {
        ChangeView approved = submitAndApprove(HOT_ROLLED_COIL, HOT_ROLLED_TIGHTER);

        assertThat(approved.change().status()).isEqualTo(ParamChangeStatus.EFFECTIVE);
        assertThat(approved.change().versionNo()).isEqualTo(1);
        CategoryDisclosureGranularity current = d.granularity.findAll().stream()
                .filter(row -> row.categoryCode().equals(HOT_ROLLED_COIL)).findFirst().orElseThrow();
        assertThat(current.granularity()).isEqualTo(DisclosureGranularityCodec.parse(HOT_ROLLED_TIGHTER));
        assertThat(current.versionNo()).isEqualTo(1);
        assertThat(current.effectiveFrom()).isEqualTo(kit.now());
        assertThat(current.changeId()).isEqualTo(approved.change().changeId());
        // 参数中心里的现行内容和它一致
        assertThat(d.ruleStore.find(CODE, HOT_ROLLED_COIL).orElseThrow().value()).isEqualTo(HOT_ROLLED_TIGHTER);
        assertThat(d.ruleStore.find(CODE, HOT_ROLLED_COIL).orElseThrow().versionNo()).isEqualTo(1);
        // 别的大类不动
        assertThat(d.granularity.version(PIPE, 1)).isEmpty();
        // 历史版本：新的在前，最后是起步值
        List<CategoryDisclosureGranularity> versions = d.history.versions(HOT_ROLLED_COIL);
        assertThat(versions).extracting(CategoryDisclosureGranularity::versionNo).containsExactly(1, 0);
        assertThat(versions.get(1).granularity()).isEqualTo(HOT_ROLLED);
        assertThat(versions.get(1).initial()).isTrue();
        // 这一条关闭了提前公告：生效时记下“已调整”的通知，由定时任务发（不在复核的请求里发）
        assertThat(kit.noticeDispatcher.dispatchPending()).isEqualTo(1);
        assertThat(kit.notices).extracting(ParamNotice::kind)
                .containsExactly(ParamNotice.Kind.REVIEW_PENDING, ParamNotice.Kind.EFFECTIVE_NOTICE);
        assertThat(kit.notices.get(1).paramType()).isEqualTo(CODE);
        assertThat(kit.notices.get(1).objectKey()).isEqualTo(HOT_ROLLED_COIL);
        // 审计：提交、复核、生效各一条，记成参数变更
        assertThat(kit.audit.of(AuditAction.PARAM_CHANGE)).filteredOn(row -> row.outcome() == AuditOutcome.SUCCESS)
                .hasSize(3);
    }

    @Test
    void 放宽的变更_复核通过后公告_到生效时间才生效_生效前读到的还是旧的() {
        LocalDateTime effectiveAt = kit.now().plusDays(7);
        ChangeView submitted = kit.as(AUDITOR, () -> kit.service.submit(d.at(PIPE, PIPE_LOOSER, effectiveAt, null)));
        ChangeView approved = kit.as(SUPER, () -> kit.service.approve(submitted.change().changeId(), "同意"));

        assertThat(approved.change().status()).isEqualTo(ParamChangeStatus.PENDING_EFFECTIVE);
        assertThat(kit.noticeDispatcher.dispatchPending()).isEqualTo(1);
        assertThat(kit.notices).extracting(ParamNotice::kind)
                .containsExactly(ParamNotice.Kind.REVIEW_PENDING, ParamNotice.Kind.ANNOUNCEMENT);
        assertThat(kit.notices.get(1).effectiveAt()).isEqualTo(effectiveAt);

        // 差一毫秒没到：不生效
        kit.clock.set(effectiveAt.minusNanos(1_000_000));
        assertThat(kit.activator.activateDue()).isZero();
        assertThat(d.granularity.version(PIPE, 1)).isEmpty();
        assertThat(d.history.at(PIPE, kit.now()).versionNo()).isZero();

        kit.clock.set(effectiveAt);
        assertThat(kit.activator.activateDue()).isEqualTo(1);
        CategoryDisclosureGranularity version = d.granularity.version(PIPE, 1).orElseThrow();
        assertThat(version.granularity()).isEqualTo(DisclosureGranularityCodec.parse(PIPE_LOOSER));
        assertThat(version.effectiveFrom()).isEqualTo(effectiveAt);
    }

    @Test
    void 待生效的变更在生效前撤销_现行的配置不变() {
        ChangeView submitted = kit.as(AUDITOR,
                () -> kit.service.submit(d.at(PIPE, PIPE_LOOSER, kit.now().plusDays(7), null)));
        kit.as(SUPER, () -> kit.service.approve(submitted.change().changeId(), "同意"));

        // 生效前撤销要另一人复核：申请以后还是会生效的，复核通过才撤销
        kit.as(AUDITOR, () -> kit.service.cancel(submitted.change().changeId(), "先不放开"));
        assertThat(kit.changes.find(submitted.change().changeId()).orElseThrow().status())
                .isEqualTo(ParamChangeStatus.CANCEL_REVIEW);
        kit.as(SUPER, () -> kit.service.approveCancel(submitted.change().changeId(), "同意撤销"));
        kit.clock.advance(Duration.ofDays(8));

        assertThat(kit.activator.activateDue()).isZero();
        assertThat(d.history.versions(PIPE)).extracting(CategoryDisclosureGranularity::versionNo)
                .containsExactly(0);
    }

    @Test
    void 连着生效几版_版本号递增_某个时刻生效的是哪一版查得出来() {
        LocalDateTime t0 = kit.now();
        submitAndApprove(HOT_ROLLED_COIL, HOT_ROLLED_TIGHTER);
        kit.clock.advance(Duration.ofDays(1));
        LocalDateTime t1 = kit.now();
        submitAndApprove(HOT_ROLLED_COIL, json("PROVINCE", "DAY", "SPEC_BAND", "PROVINCE", "MONTH"));
        kit.clock.advance(Duration.ofDays(1));
        LocalDateTime t2 = kit.now();
        submitAndApprove(HOT_ROLLED_COIL, json("PROVINCE", "TEN_DAY", "MATERIAL", "PROVINCE", "QUARTER"));
        kit.clock.advance(Duration.ofHours(1));

        assertThat(d.history.versions(HOT_ROLLED_COIL)).extracting(CategoryDisclosureGranularity::versionNo)
                .containsExactly(3, 2, 1, 0);
        // 起步值没有生效时间：第一版生效之前的任何时刻都是它
        assertThat(d.history.at(HOT_ROLLED_COIL, t0.minusYears(3)).versionNo()).isZero();
        assertThat(d.history.at(HOT_ROLLED_COIL, t0.minusNanos(1_000_000)).versionNo()).isZero();
        // 正好在生效的那一刻：算新的一版
        assertThat(d.history.at(HOT_ROLLED_COIL, t0).versionNo()).isEqualTo(1);
        assertThat(d.history.at(HOT_ROLLED_COIL, t1.minusNanos(1_000_000)).versionNo()).isEqualTo(1);
        assertThat(d.history.at(HOT_ROLLED_COIL, t1).versionNo()).isEqualTo(2);
        assertThat(d.history.at(HOT_ROLLED_COIL, t2).versionNo()).isEqualTo(3);
        assertThat(d.history.at(HOT_ROLLED_COIL, kit.now()).granularity())
                .isEqualTo(DisclosureGranularityCodec.parse(
                        json("PROVINCE", "TEN_DAY", "MATERIAL", "PROVINCE", "QUARTER")));
        // 别的大类一直是起步值
        assertThat(d.history.at(PIPE, kit.now()).versionNo()).isZero();
    }

    @Test
    void 查的时刻晚于现在的不答() {
        BizException error = org.assertj.core.api.Assertions.catchThrowableOfType(BizException.class,
                () -> d.history.at(PIPE, kit.now().plusSeconds(1)));

        assertThat(error.errorCode()).isEqualTo(DisclosureParamErrorCode.TIME_IN_FUTURE);
    }

    @Test
    void 表里没有的大类_起步是最粗的一组_生效一版以后历史里是新的一版加最粗的那一组() {
        assertThat(d.history.versions(UNCONFIGURED)).containsExactly(
                CategoryDisclosureGranularity.fallback(UNCONFIGURED));
        assertThat(d.history.at(UNCONFIGURED, kit.now()).granularity()).isEqualTo(DisclosureGranularity.FALLBACK);

        // 新建的大类到材质：从最粗的一组放开到材质是放宽，要提前公告
        ChangeView submitted = kit.as(AUDITOR, () -> kit.service.submit(d.at(UNCONFIGURED,
                json("PROVINCE", "TEN_DAY", "MATERIAL", "PROVINCE", "MONTH"), kit.now().plusDays(7), null)));
        assertThat(submitted.change().beforeValue()).isEqualTo(json(DisclosureGranularity.FALLBACK));
        kit.as(SUPER, () -> kit.service.approve(submitted.change().changeId(), "同意"));
        kit.clock.advance(Duration.ofDays(7));
        assertThat(kit.activator.activateDue()).isEqualTo(1);

        List<CategoryDisclosureGranularity> versions = d.history.versions(UNCONFIGURED);
        assertThat(versions).extracting(CategoryDisclosureGranularity::versionNo).containsExactly(1, 0);
        assertThat(versions.get(1).granularity()).isEqualTo(DisclosureGranularity.FALLBACK);
    }

    @Test
    void 披露粒度的表写不进去时_这条变更不算生效() {
        ChangeView submitted = kit.as(AUDITOR,
                () -> kit.service.submit(d.at(PIPE, PIPE_LOOSER, kit.now().plusDays(7), null)));
        kit.as(SUPER, () -> kit.service.approve(submitted.change().changeId(), "同意"));
        kit.clock.advance(Duration.ofDays(7));

        d.granularity.failWrites(true);
        // 生效任务这一轮没有成；内存里的存取没有事务，回滚的效果在连真库的 IT 里看
        assertThat(kit.activator.activateDue()).isZero();
        assertThat(d.granularity.version(PIPE, 1)).isEmpty();
    }

    @Test
    void 别的类型的变更生效时_不碰披露粒度的表() {
        d.granularity.failWrites(true);
        // 拿“把 k 调大”当例子：最小回补批量先放到 10，给 k 留出余地
        kit.withBackfillBatchHeadroom();

        ChangeView submitted = kit.as(AUDITOR, () -> kit.service.submit(kit.platformNow("disclosure.k", "6")));
        assertThat(kit.as(SUPER, () -> kit.service.approve(submitted.change().changeId(), "同意")).change()
                .status()).isEqualTo(ParamChangeStatus.EFFECTIVE);
        assertThat(d.granularity.findAll()).extracting(CategoryDisclosureGranularity::versionNo).containsOnly(0);
    }

    @Test
    void 参数中心的现行内容和在途变更_页面接口用得上() {
        ChangeView submitted = kit.as(AUDITOR, () -> kit.service.submit(d.now(HOT_ROLLED_COIL, HOT_ROLLED_TIGHTER)));

        ObjectView object = kit.as(SUPER, () -> kit.service.object(CODE, HOT_ROLLED_COIL));

        assertThat(object.objectName()).isEqualTo("热轧板卷");
        assertThat(object.versionNo()).isZero();
        assertThat(object.value()).isEqualTo(json(HOT_ROLLED));
        assertThat(object.inFlight().change().changeId()).isEqualTo(submitted.change().changeId());
        assertThat(object.inFlight().canApprove()).isTrue();
        assertThat(kit.as(AUDITOR, () -> kit.service.object(CODE, HOT_ROLLED_COIL)).inFlight().canApprove())
                .isFalse();
    }
}
