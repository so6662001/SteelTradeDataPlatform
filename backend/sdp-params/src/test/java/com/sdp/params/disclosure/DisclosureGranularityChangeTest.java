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
import static org.assertj.core.api.Assertions.catchThrowableOfType;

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
import com.sdp.common.params.disclosure.DisclosureWholePeriod;
import com.sdp.common.params.event.ParamNotice;
import com.sdp.params.EffectiveMode;
import com.sdp.params.ParamChange;
import com.sdp.params.ParamChangeStatus;
import com.sdp.params.ParamTestKit;
import com.sdp.params.ParamViews.ChangeView;
import com.sdp.params.ParamViews.ObjectView;
import com.sdp.params.SubmitCommand;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * 分品类披露粒度走参数中心的提交、另一人复核、到时间生效、历史版本（存取都在内存里；连真库的见 persistence.biz 包里的 IT）。
 */
class DisclosureGranularityChangeTest {

    private static final String CODE = DisclosureGranularityChangeType.CODE;
    /** 热轧板卷收紧：整周期从跟默认值（旬）改成单独设月。 */
    private static final String HOT_ROLLED_TIGHTER = json("CITY", "DAY", "SPEC_BAND", "NATIONAL", "MONTH");
    /** 管材放宽：单独设的整周期从月放到旬。 */
    private static final String PIPE_LOOSER = json("CITY", "DAY", "SPEC_BAND", "NATIONAL", "TEN_DAY");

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
        assertThat(d.type.direction(PIPE, before, json("PROVINCE", "DAY", "SPEC_BAND", "NATIONAL", "MONTH")))
                .isEqualTo(ChangeDirection.TIGHTEN);
        assertThat(d.type.direction(PIPE, before, json("CITY", "DAY", "MATERIAL", "NATIONAL", "QUARTER")))
                .isEqualTo(ChangeDirection.TIGHTEN);
        // 整周期变细、规格层级变粗：按放宽
        assertThat(d.type.direction(PIPE, before, json("CITY", "DAY", "MATERIAL", "NATIONAL", "TEN_DAY")))
                .isEqualTo(ChangeDirection.LOOSEN);
        // 原来的内容是 2026-12 以前的写法（品名以下到省）：读得懂，改成全国是变粗
        assertThat(d.type.direction(PIPE, json("CITY", "DAY", "SPEC_BAND", "PROVINCE", "MONTH"), json(COMMON)))
                .isEqualTo(ChangeDirection.TIGHTEN);
        assertThat(d.type.direction(PIPE, json("CITY", "DAY", "SPEC_BAND", "CITY", "TEN_DAY"),
                json("CITY", "DAY", "SPEC_BAND", "NATIONAL", null))).isEqualTo(ChangeDirection.TIGHTEN);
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
                + ":\"DAY\", \"specLevel\":\"SPEC_BAND\", \"subProductRegion\":\"NATIONAL\" } "))
                .isEqualTo(json(COMMON));
        // 不单独设整周期：不写这一项和写 null 整理出来一样
        assertThat(d.type.normalize(PIPE, "{\"finestRegion\":\"CITY\",\"finestTime\":\"DAY\","
                + "\"specLevel\":\"SPEC_BAND\",\"subProductRegion\":\"NATIONAL\"}")).isEqualTo(json(HOT_ROLLED))
                .isEqualTo(d.type.normalize(PIPE, json("CITY", "DAY", "SPEC_BAND", "NATIONAL", null)))
                .endsWith("\"wholePeriod\":null}");
        assertThat(d.type.describe(PIPE, json(COMMON)))
                .isEqualTo("品名一级：地级市、日；规格层级：规格段；品名以下：全国、整月");
        assertThat(d.type.describe(PIPE, json(HOT_ROLLED)))
                .isEqualTo("品名一级：地级市、日；规格层级：规格段；品名以下：全国、整周期跟全平台默认值");
        // 以前的变更单上的内容（品名以下到省、地级市）照样说得出来
        assertThat(d.type.describe(PIPE, json("CITY", "DAY", "SPEC_BAND", "PROVINCE", "MONTH")))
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
        assertThat(change.beforeLabel())
                .isEqualTo("品名一级：地级市、日；规格层级：规格段；品名以下：全国、整周期跟全平台默认值");
        assertThat(change.afterLabel()).isEqualTo("品名一级：地级市、日；规格层级：规格段；品名以下：全国、整月");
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
                () -> kit.service.submit(d.now(PIPE, json("CITY", "DAY", "SPEC_BAND", "NATIONAL", "DAY"))),
                DisclosureParamErrorCode.WHOLE_PERIOD_INVALID).getMessage()).contains("不能配到日");
        kit.rejected(AUDITOR,
                () -> kit.service.submit(d.now(PIPE, json("CITY", "DAY", "SPEC_BAND", "NATIONAL", "WEEK"))),
                DisclosureParamErrorCode.WHOLE_PERIOD_INVALID);
        // 单独设的整周期比品名一级的最细时间粒度（月）细
        assertThat(kit.rejected(AUDITOR,
                () -> kit.service.submit(d.now(PIPE, json("CITY", "MONTH", "SPEC_BAND", "NATIONAL", "TEN_DAY"))),
                DisclosureParamErrorCode.SUB_PRODUCT_TOO_FINE).getMessage()).contains("整周期");
        kit.rejected(AUDITOR, () -> kit.service.submit(d.now(PIPE, "不是 JSON")),
                DisclosureParamErrorCode.GRANULARITY_INVALID);
        assertThat(kit.audit.rows()).isEmpty();
    }

    @Test
    void 内容和现行的一样的不收_同一个大类同时只能有一条在途的变更_不同的大类互不影响() {
        kit.rejected(AUDITOR, () -> kit.service.submit(d.now(PIPE, json(COMMON))), ParamErrorCode.VALUE_UNCHANGED);

        kit.as(AUDITOR, () -> kit.service.submit(d.now(HOT_ROLLED_COIL, HOT_ROLLED_TIGHTER)));
        kit.rejected(SUPER, () -> kit.service.submit(
                d.now(HOT_ROLLED_COIL, json("PROVINCE", "DAY", "SPEC_BAND", "NATIONAL", "MONTH"))),
                ParamErrorCode.CHANGE_IN_FLIGHT);
        assertThat(kit.as(SUPER, () -> kit.service.submit(
                d.now(PIPE, json("PROVINCE", "DAY", "SPEC_BAND", "NATIONAL", "MONTH")))).change().status())
                .isEqualTo(ParamChangeStatus.IN_REVIEW);
    }

    @Test
    void 没有这个大类的不收_停用的大类不能调整() {
        kit.rejected(AUDITOR, () -> kit.service.submit(d.now("T_M4_03_NO_SUCH", json(COMMON))),
                ParamErrorCode.UNKNOWN_OBJECT);
        kit.rejected(AUDITOR, () -> kit.service.submit(
                d.now(DISABLED, json("PROVINCE", "DAY", "SPEC_BAND", "NATIONAL", "MONTH"))),
                DisclosureParamErrorCode.CATEGORY_DISABLED);
        assertThat(kit.audit.rows()).isEmpty();
    }

    @Test
    void 规格层级不能超出大类现在的标准化深度() {
        // 不锈钢现在只到品名（L2）：开放到材质、规格段都不行
        assertThat(kit.rejected(AUDITOR, () -> kit.service.submit(d.at(STAINLESS_STEEL,
                json("PROVINCE", "TEN_DAY", "MATERIAL", "NATIONAL", "MONTH"), kit.now().plusDays(7), 7)),
                DisclosureParamErrorCode.SPEC_LEVEL_BEYOND_DEPTH).getMessage()).contains("品名");
        kit.rejected(AUDITOR, () -> kit.service.submit(d.at(STAINLESS_STEEL,
                json("PROVINCE", "TEN_DAY", "SPEC_BAND", "NATIONAL", "MONTH"), kit.now().plusDays(7), 7)),
                DisclosureParamErrorCode.SPEC_LEVEL_BEYOND_DEPTH);
        // 新建的大类到材质（L3）：材质可以，规格段不行
        kit.rejected(AUDITOR, () -> kit.service.submit(d.at(UNCONFIGURED,
                json("PROVINCE", "TEN_DAY", "SPEC_BAND", "NATIONAL", "MONTH"), kit.now().plusDays(7), 7)),
                DisclosureParamErrorCode.SPEC_LEVEL_BEYOND_DEPTH);
        assertThat(kit.as(AUDITOR, () -> kit.service.submit(d.at(UNCONFIGURED,
                json("PROVINCE", "TEN_DAY", "MATERIAL", "NATIONAL", "MONTH"), kit.now().plusDays(7), 7)))
                .change().direction()).isEqualTo(ChangeDirection.LOOSEN);
    }

    @Test
    void 大类下面没有启用的品名时_规格层级只能到品名() {
        d.categories.put("T_M4_03_EMPTY", "T-M4-03 没有品名的大类", true, null);

        kit.rejected(AUDITOR, () -> kit.service.submit(d.at("T_M4_03_EMPTY",
                json("PROVINCE", "TEN_DAY", "MATERIAL", "NATIONAL", "MONTH"), kit.now().plusDays(7), 7)),
                DisclosureParamErrorCode.SPEC_LEVEL_BEYOND_DEPTH);
        assertThat(kit.as(AUDITOR, () -> kit.service.submit(d.now("T_M4_03_EMPTY",
                json("PROVINCE", "MONTH", "PRODUCT", "NATIONAL", "MONTH")))).change().direction())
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
                d.now(PIPE, json("CITY", "DAY", "SPEC_BAND", "NATIONAL", "QUARTER"))),
                DisclosureParamErrorCode.FINER_THAN_GLOBAL).getMessage()).contains("地区");
        assertThat(kit.as(AUDITOR, () -> kit.service.submit(
                d.now(PIPE, json("PROVINCE", "DAY", "SPEC_BAND", "NATIONAL", "QUARTER")))).change().status())
                .isEqualTo(ParamChangeStatus.IN_REVIEW);

        d.platformStore.put(new EffectiveContent(PlatformParams.CHANGE_TYPE, "disclosure.finestTime", 1,
                "WEEK", now, 2L), now);
        assertThat(kit.rejected(AUDITOR, () -> kit.service.submit(
                d.now(HOT_ROLLED_COIL, json("PROVINCE", "DAY", "SPEC_BAND", "NATIONAL", "MONTH"))),
                DisclosureParamErrorCode.FINER_THAN_GLOBAL).getMessage()).contains("时间");
        assertThat(kit.as(AUDITOR, () -> kit.service.submit(
                d.now(HOT_ROLLED_COIL, json("PROVINCE", "WEEK", "SPEC_BAND", "NATIONAL", "MONTH")))).change()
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
                d.now(PIPE, json("CITY", "DAY", "SPEC_BAND", "NATIONAL", "QUARTER"))));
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
        submitAndApprove(HOT_ROLLED_COIL, json("PROVINCE", "DAY", "SPEC_BAND", "NATIONAL", "MONTH"));
        kit.clock.advance(Duration.ofDays(1));
        LocalDateTime t2 = kit.now();
        submitAndApprove(HOT_ROLLED_COIL, json("PROVINCE", "TEN_DAY", "MATERIAL", "NATIONAL", "QUARTER"));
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
                        json("PROVINCE", "TEN_DAY", "MATERIAL", "NATIONAL", "QUARTER")));
        // 别的大类一直是起步值
        assertThat(d.history.at(PIPE, kit.now()).versionNo()).isZero();
    }

    @Test
    void 查的时刻晚于现在的不答() {
        BizException error = catchThrowableOfType(BizException.class,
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
                json("PROVINCE", "TEN_DAY", "MATERIAL", "NATIONAL", "MONTH"), kit.now().plusDays(7), null)));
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

    // ---------------------------------------------------------------- 品名以下可组合的地区只能是全国（T-M4-24）

    @Test
    void 品名以下可组合的地区带省或地级市的_提交时一律拒绝_错误码3980_什么都没有留下() {
        for (String region : List.of("PROVINCE", "CITY")) {
            // 立即生效的、指定时间并提前公告的、别的项同时收紧的，都不收
            BizException now = kit.rejected(AUDITOR,
                    () -> kit.service.submit(d.now(PIPE, json("CITY", "DAY", "SPEC_BAND", region, "MONTH"))),
                    DisclosureRuleErrorCode.SUB_PRODUCT_REGION_NOT_NATIONAL);
            assertThat(now.errorCode().code()).isEqualTo(3980);
            assertThat(now.errorCode().httpStatus()).isEqualTo(409);
            assertThat(now.getMessage()).contains("只能选全国").contains("省").contains("地级市");
            kit.rejected(AUDITOR, () -> kit.service.submit(d.at(PIPE,
                    json("CITY", "DAY", "SPEC_BAND", region, "TEN_DAY"), kit.now().plusDays(30), 30)),
                    DisclosureRuleErrorCode.SUB_PRODUCT_REGION_NOT_NATIONAL);
            kit.rejected(SUPER, () -> kit.service.submit(d.now(HOT_ROLLED_COIL,
                    json("PROVINCE", "MONTH", "PRODUCT", region, "YEAR"))),
                    DisclosureRuleErrorCode.SUB_PRODUCT_REGION_NOT_NATIONAL);
            // 新建的大类也一样
            kit.rejected(AUDITOR, () -> kit.service.submit(d.at(UNCONFIGURED,
                    json("PROVINCE", "TEN_DAY", "MATERIAL", region, null), kit.now().plusDays(7), 7)),
                    DisclosureRuleErrorCode.SUB_PRODUCT_REGION_NOT_NATIONAL);
        }
        assertThat(kit.audit.rows()).isEmpty();
        assertThat(kit.notices).isEmpty();
        assertThat(d.granularity.findAll()).extracting(CategoryDisclosureGranularity::versionNo).containsOnly(0);
        assertThat(kit.as(SUPER, () -> kit.service.object(CODE, PIPE)).inFlight()).isNull();
    }

    @Test
    void 品名以下可组合的地区_没有任何全平台参数能把省或地级市放开() {
        // 全平台的各项披露参数都调到最宽的一档，带省、地级市的照样不收
        LocalDateTime now = kit.now();
        d.platformStore.put(new EffectiveContent(PlatformParams.CHANGE_TYPE, "disclosure.finestRegion", 1, "CITY",
                now, 1L), now);
        d.platformStore.put(new EffectiveContent(PlatformParams.CHANGE_TYPE, "disclosure.finestTime", 1, "DAY_T1",
                now, 2L), now);
        d.defaultWholePeriod("TEN_DAY");

        kit.rejected(AUDITOR,
                () -> kit.service.submit(d.now(PIPE, json("CITY", "DAY", "SPEC_BAND", "PROVINCE", "MONTH"))),
                DisclosureRuleErrorCode.SUB_PRODUCT_REGION_NOT_NATIONAL);
        // 平台参数里也没有管这一项的参数
        assertThat(PlatformParams.all()).noneMatch(definition -> definition.code().toLowerCase()
                .contains("subproduct"));
    }

    @Test
    void 复核时再查一遍_规则生效以前提交的带省的变更_通不过_只能驳回或撤回() {
        // 摆出一条 2026-12 以前提交、还在待复核的变更：内容里品名以下到省
        ChangeView template = kit.as(AUDITOR, () -> kit.service.submit(d.now(HOT_ROLLED_COIL, HOT_ROLLED_TIGHTER)));
        long changeId = template.change().changeId() + 1_000;
        String legacy = json("CITY", "DAY", "SPEC_BAND", "PROVINCE", "QUARTER");
        kit.changes.insert(template.change().toBuilder().changeId(changeId).changeNo("DSG-20261130-0001")
                .objectKey(PIPE).objectName("管材").beforeValue(json(COMMON)).afterValue(legacy).build(), null);

        kit.rejected(SUPER, () -> kit.service.approve(changeId, "同意"),
                DisclosureRuleErrorCode.SUB_PRODUCT_REGION_NOT_NATIONAL);
        assertThat(kit.changes.find(changeId).orElseThrow().status()).isEqualTo(ParamChangeStatus.IN_REVIEW);
        assertThat(d.granularity.findAll()).extracting(CategoryDisclosureGranularity::versionNo).containsOnly(0);
        assertThat(kit.as(SUPER, () -> kit.service.reject(changeId, "品名以下只出全国，请重新提交")).change().status())
                .isEqualTo(ParamChangeStatus.REJECTED);
    }

    @Test
    void 现行内容还是以前的写法的大类_提交改成全国的变更照常走_算收紧() {
        // 这个大类在规则生效以前生效过一版，参数中心里现行的内容带着省
        String legacy = json("CITY", "DAY", "SPEC_BAND", "PROVINCE", "MONTH");
        d.ruleStore.put(new EffectiveContent(CODE, PIPE, 1, legacy, kit.now().minusDays(30), 77L), kit.now());

        ChangeView view = kit.as(AUDITOR, () -> kit.service.submit(d.now(PIPE, json(COMMON))));

        assertThat(view.change().beforeValue()).isEqualTo(legacy);
        assertThat(view.change().beforeLabel()).isEqualTo("品名一级：地级市、日；规格层级：规格段；品名以下：省、整月");
        assertThat(view.change().direction()).isEqualTo(ChangeDirection.TIGHTEN);
        assertThat(kit.as(SUPER, () -> kit.service.approve(view.change().changeId(), "同意")).change().status())
                .isEqualTo(ParamChangeStatus.EFFECTIVE);
        assertThat(d.granularity.version(PIPE, 2).orElseThrow().granularity()).isEqualTo(COMMON);
    }

    // ---------------------------------------------------------------- 整周期：全平台默认值和按大类单独设（T-M4-25）

    @Test
    void 单独设的整周期比默认值细的_提交时拒绝_错误码3981_一样粗和更粗的收() {
        d.defaultWholePeriod("MONTH");

        BizException error = kit.rejected(AUDITOR,
                () -> kit.service.submit(d.at(PIPE, PIPE_LOOSER, kit.now().plusDays(7), 7)),
                DisclosureRuleErrorCode.WHOLE_PERIOD_FINER_THAN_DEFAULT);
        assertThat(error.errorCode().code()).isEqualTo(3981);
        assertThat(error.errorCode().httpStatus()).isEqualTo(409);
        assertThat(error.getMessage()).contains("不能比全平台默认值更细").contains("现在的默认值是月");
        assertThat(kit.audit.rows()).isEmpty();

        // 和默认值一样粗：收（内容和现行的不同才收，所以用热轧板卷，它现在没有单独设）
        assertThat(kit.as(AUDITOR, () -> kit.service.submit(d.now(HOT_ROLLED_COIL, HOT_ROLLED_TIGHTER))).change()
                .status()).isEqualTo(ParamChangeStatus.IN_REVIEW);
        // 比默认值粗：收
        assertThat(kit.as(AUDITOR, () -> kit.service.submit(
                d.now(PIPE, json("CITY", "DAY", "SPEC_BAND", "NATIONAL", "QUARTER")))).change().status())
                .isEqualTo(ParamChangeStatus.IN_REVIEW);
    }

    @Test
    void 单独设的整周期和默认值比_四档默认值下每一档都对() {
        List<String> periods = List.of("TEN_DAY", "MONTH", "QUARTER", "YEAR");
        for (int defaultIndex = 0; defaultIndex < periods.size(); defaultIndex++) {
            for (int ownIndex = 0; ownIndex < periods.size(); ownIndex++) {
                DisclosureTestKit fresh = new DisclosureTestKit();
                fresh.defaultWholePeriod(periods.get(defaultIndex));
                String value = json("PROVINCE", "DAY", "MATERIAL", "NATIONAL", periods.get(ownIndex));
                String what = "默认 " + periods.get(defaultIndex) + " 单独设 " + periods.get(ownIndex);
                BizException error = catchThrowableOfType(BizException.class,
                        () -> fresh.kit.as(AUDITOR, () -> fresh.kit.service.submit(
                                fresh.at(HOT_ROLLED_COIL, value, fresh.kit.now().plusDays(7), 7))));
                if (ownIndex < defaultIndex) {
                    assertThat(error).as(what).isNotNull();
                    assertThat(error.errorCode()).as(what)
                            .isEqualTo(DisclosureRuleErrorCode.WHOLE_PERIOD_FINER_THAN_DEFAULT);
                } else {
                    assertThat(error).as(what).isNull();
                }
            }
        }
    }

    @Test
    void 不单独设的_默认值是哪一档都收() {
        for (String period : List.of("TEN_DAY", "MONTH", "QUARTER", "YEAR")) {
            DisclosureTestKit fresh = new DisclosureTestKit();
            fresh.defaultWholePeriod(period);
            assertThat(fresh.kit.as(AUDITOR, () -> fresh.kit.service.submit(fresh.at(PIPE,
                    json("CITY", "DAY", "SPEC_BAND", "NATIONAL", null), fresh.kit.now().plusDays(7), 7))).change()
                    .status()).as(period).isEqualTo(ParamChangeStatus.IN_REVIEW);
        }
    }

    @Test
    void 复核时再查一遍_提交以后默认值改粗了_比新默认值细的通不过() {
        ChangeView submitted = kit.as(AUDITOR, () -> kit.service.submit(d.now(HOT_ROLLED_COIL, HOT_ROLLED_TIGHTER)));
        d.defaultWholePeriod("QUARTER");

        kit.rejected(SUPER, () -> kit.service.approve(submitted.change().changeId(), "同意"),
                DisclosureRuleErrorCode.WHOLE_PERIOD_FINER_THAN_DEFAULT);
        assertThat(d.granularity.findAll()).extracting(CategoryDisclosureGranularity::versionNo).containsOnly(0);
    }

    @Test
    void 方向_整周期比的是实际执行的值_默认值不同同一个改动方向不同() {
        String ownMonth = json(COMMON);
        String notSet = json("CITY", "DAY", "SPEC_BAND", "NATIONAL", null);

        // 默认值是旬：月改成不单独设，实际执行的从月变成旬，放宽；反过来是收紧
        assertThat(d.type.direction(PIPE, ownMonth, notSet)).isEqualTo(ChangeDirection.LOOSEN);
        assertThat(d.type.direction(PIPE, notSet, ownMonth)).isEqualTo(ChangeDirection.TIGHTEN);
        // 默认值是月：月改成不单独设，实际执行的还是月，不算放宽
        d.defaultWholePeriod("MONTH");
        assertThat(d.type.direction(PIPE, ownMonth, notSet)).isEqualTo(ChangeDirection.TIGHTEN);
        // 默认值是季：不单独设改成单独设年是收紧；单独设年改成不单独设，实际执行的从年变成季，放宽
        d.defaultWholePeriod("QUARTER");
        String ownYear = json("CITY", "DAY", "SPEC_BAND", "NATIONAL", "YEAR");
        assertThat(d.type.direction(PIPE, notSet, ownYear)).isEqualTo(ChangeDirection.TIGHTEN);
        assertThat(d.type.direction(PIPE, ownYear, notSet)).isEqualTo(ChangeDirection.LOOSEN);
    }

    @Test
    void 方向_默认值读不到时说不清_按要提前公告的那一类() {
        d.platformStore.put(new EffectiveContent(PlatformParams.CHANGE_TYPE, "disclosure.wholePeriod", 1,
                "不认识的选项", kit.now(), 1L), kit.now());

        assertThat(d.type.direction(PIPE, json(COMMON), PIPE_LOOSER)).isEqualTo(ChangeDirection.ADJUST);
        assertThat(d.type.minAnnounceDays(PIPE, ChangeDirection.ADJUST)).isEqualTo(7);
    }

    @Test
    void 单独设照规则型变更走_改细按放宽类至少提前七天公告不能关闭_改粗按收紧类默认七天公告可以关闭但要填原因() {
        // 改细：管材单独设的月改成不单独设，实际执行的变成旬
        String notSet = json("CITY", "DAY", "SPEC_BAND", "NATIONAL", null);
        kit.rejected(AUDITOR, () -> kit.service.submit(d.now(PIPE, notSet)), ParamErrorCode.EFFECTIVE_TIME_INVALID);
        kit.rejected(AUDITOR, () -> kit.service.submit(d.at(PIPE, notSet, kit.now().plusDays(7), 6)),
                ParamErrorCode.ANNOUNCE_DAYS_INSUFFICIENT);
        kit.rejected(AUDITOR, () -> kit.service.submit(new SubmitCommand(CODE, PIPE, notSet, "测试：改细不能关闭公告",
                EffectiveMode.AT_TIME, kit.now().plusDays(7), null, ParamTestKit.ANNOUNCE_OFF_REASON, Boolean.TRUE)),
                ParamErrorCode.ANNOUNCE_DAYS_INSUFFICIENT);
        ChangeView loosen = kit.as(AUDITOR, () -> kit.service.submit(d.at(PIPE, notSet, kit.now().plusDays(7), null)));
        assertThat(loosen.change().direction()).isEqualTo(ChangeDirection.LOOSEN);
        assertThat(loosen.change().announceDays()).isEqualTo(7);
        assertThat(loosen.change().reviewRequired()).isTrue();
        // 另一人复核：自己不行
        kit.rejected(AUDITOR, () -> kit.service.approve(loosen.change().changeId(), "自己复核"),
                ParamErrorCode.SELF_REVIEW_FORBIDDEN);

        // 改粗：热轧板卷从跟默认值改成单独设月。不填公告天数、也不关闭的，默认提前七天
        ChangeView tighten = kit.as(AUDITOR, () -> kit.service.submit(new SubmitCommand(CODE, HOT_ROLLED_COIL,
                HOT_ROLLED_TIGHTER, "测试：改粗默认提前七天", EffectiveMode.AT_TIME, kit.now().plusDays(7), null, null,
                null)));
        assertThat(tighten.change().direction()).isEqualTo(ChangeDirection.TIGHTEN);
        assertThat(tighten.change().announceDays()).isEqualTo(7);
        assertThat(tighten.change().reviewRequired()).isTrue();
        // 关闭公告不填原因的不收
        kit.rejected(SUPER, () -> kit.service.submit(new SubmitCommand(CODE, STAINLESS_STEEL,
                json("PROVINCE", "TEN_DAY", "PRODUCT", "NATIONAL", "YEAR"), "测试：关闭公告要填原因",
                EffectiveMode.ON_APPROVAL, null, null, null, Boolean.TRUE)),
                ParamErrorCode.ANNOUNCE_OFF_REASON_REQUIRED);
        // 填了原因的可以关闭，复核通过后即生效
        assertThat(kit.as(SUPER, () -> kit.service.submit(new SubmitCommand(CODE, STAINLESS_STEEL,
                json("PROVINCE", "TEN_DAY", "PRODUCT", "NATIONAL", "YEAR"), "测试：关闭公告填了原因",
                EffectiveMode.ON_APPROVAL, null, null, ParamTestKit.ANNOUNCE_OFF_REASON, Boolean.TRUE))).change()
                .announceDays()).isZero();
    }

    @Test
    void 单独设的变更生效以后_版本里记的是单独设的值_不单独设的记成空() {
        submitAndApprove(HOT_ROLLED_COIL, HOT_ROLLED_TIGHTER);
        assertThat(d.granularity.version(HOT_ROLLED_COIL, 1).orElseThrow().granularity().wholePeriod())
                .isEqualTo(DisclosureWholePeriod.MONTH);

        // 再改粗别的项、同时把整周期改回不单独设：默认值调到月以后这样改不算放宽
        d.defaultWholePeriod("MONTH");
        kit.clock.advance(Duration.ofDays(1));
        submitAndApprove(HOT_ROLLED_COIL, json("PROVINCE", "DAY", "SPEC_BAND", "NATIONAL", null));
        CategoryDisclosureGranularity second = d.granularity.version(HOT_ROLLED_COIL, 2).orElseThrow();
        assertThat(second.granularity().wholePeriodSet()).isFalse();
        assertThat(d.ruleStore.find(CODE, HOT_ROLLED_COIL).orElseThrow().value()).endsWith("\"wholePeriod\":null}");
        // 历史里原来的一版不动
        assertThat(d.history.versions(HOT_ROLLED_COIL)).extracting(v -> v.granularity().wholePeriod())
                .containsExactly(null, DisclosureWholePeriod.MONTH, null);
    }

    @Test
    void 全平台默认值登记成了防反推参数_四档_起步值旬_调细是放宽_调粗是收紧() {
        var definition = PlatformParams.find("disclosure.wholePeriod").orElseThrow();

        assertThat(definition).isSameAs(PlatformParams.DISCLOSURE_WHOLE_PERIOD);
        assertThat(definition.options()).extracting(option -> option.value())
                .containsExactly("TEN_DAY", "MONTH", "QUARTER", "YEAR");
        assertThat(definition.options()).extracting(option -> option.label()).containsExactly("旬", "月", "季", "年");
        assertThat(definition.defaultValue()).isEqualTo("TEN_DAY");
        assertThat(definition.group()).isEqualTo(PlatformParams.DISCLOSURE_K.group());
        assertThat(definition.reviewRequired()).isTrue();
        assertThat(definition.direction("MONTH", "TEN_DAY")).isEqualTo(ChangeDirection.LOOSEN);
        assertThat(definition.direction("TEN_DAY", "MONTH")).isEqualTo(ChangeDirection.TIGHTEN);
        assertThat(definition.direction("YEAR", "QUARTER")).isEqualTo(ChangeDirection.LOOSEN);
    }

    @Test
    void 改全平台默认值_只有安全审计员和超级管理员能提交_另一人复核_配到日周的不收() {
        kit.rejected(OPERATOR, () -> kit.service.submit(kit.platformNow("disclosure.wholePeriod", "MONTH")),
                CommonErrorCode.FORBIDDEN);
        kit.rejected(UPSTREAM_ADMIN, () -> kit.service.submit(kit.platformNow("disclosure.wholePeriod", "MONTH")),
                CommonErrorCode.FORBIDDEN);
        for (String invalid : List.of("DAY", "WEEK", "DAY_T1", "HALF_YEAR", "")) {
            BizException error = catchThrowableOfType(BizException.class,
                    () -> kit.as(AUDITOR, () -> kit.service.submit(kit.platformNow("disclosure.wholePeriod", invalid))));
            assertThat(error).as(invalid).isNotNull();
        }

        ChangeView submitted = kit.as(AUDITOR,
                () -> kit.service.submit(kit.platformNow("disclosure.wholePeriod", "MONTH")));
        assertThat(submitted.change().status()).isEqualTo(ParamChangeStatus.IN_REVIEW);
        assertThat(submitted.change().direction()).isEqualTo(ChangeDirection.TIGHTEN);
        assertThat(submitted.change().reviewRequired()).isTrue();
        kit.rejected(AUDITOR, () -> kit.service.approve(submitted.change().changeId(), "自己复核"),
                ParamErrorCode.SELF_REVIEW_FORBIDDEN);
        assertThat(kit.as(SUPER, () -> kit.service.approve(submitted.change().changeId(), "同意")).change().status())
                .isEqualTo(ParamChangeStatus.EFFECTIVE);
        assertThat(d.paramReader.fresh().choice(PlatformParams.DISCLOSURE_WHOLE_PERIOD)).isEqualTo("MONTH");
    }

    @Test
    void 改全平台默认值_调细是放宽_至少提前七天公告_不能复核通过后即生效() {
        d.defaultWholePeriod("MONTH");

        kit.rejected(AUDITOR, () -> kit.service.submit(kit.platformNow("disclosure.wholePeriod", "TEN_DAY")),
                ParamErrorCode.EFFECTIVE_TIME_INVALID);
        kit.rejected(AUDITOR, () -> kit.service.submit(
                kit.platform("disclosure.wholePeriod", "TEN_DAY", kit.now().plusDays(7), 3)),
                ParamErrorCode.ANNOUNCE_DAYS_INSUFFICIENT);
        ChangeView submitted = kit.as(AUDITOR, () -> kit.service.submit(
                kit.platform("disclosure.wholePeriod", "TEN_DAY", kit.now().plusDays(7), null)));
        assertThat(submitted.change().direction()).isEqualTo(ChangeDirection.LOOSEN);
        assertThat(submitted.change().announceDays()).isEqualTo(7);
    }
}
