package com.sdp.params;

import static com.sdp.params.ParamTestKit.AUDITOR;
import static com.sdp.params.ParamTestKit.AUDITOR_2;
import static com.sdp.params.ParamTestKit.DOWNSTREAM_ADMIN;
import static com.sdp.params.ParamTestKit.FINANCE;
import static com.sdp.params.ParamTestKit.MASTER;
import static com.sdp.params.ParamTestKit.OPERATOR;
import static com.sdp.params.ParamTestKit.QUALITY;
import static com.sdp.params.ParamTestKit.SUPER;
import static com.sdp.params.ParamTestKit.UPSTREAM_ADMIN;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sdp.common.audit.AuditAction;
import com.sdp.common.audit.AuditErrorCode;
import com.sdp.common.audit.AuditOutcome;
import com.sdp.common.auth.AccessLevel;
import com.sdp.common.auth.FeatureAction;
import com.sdp.common.auth.Role;
import com.sdp.common.auth.RolePermissions;
import com.sdp.common.context.CurrentUser;
import com.sdp.common.error.BizException;
import com.sdp.common.error.CommonErrorCode;
import com.sdp.common.params.ChangeDirection;
import com.sdp.common.params.ParamDefinition;
import com.sdp.common.params.ParamErrorCode;
import com.sdp.common.params.ParamValueType;
import com.sdp.common.params.PlatformParams;
import com.sdp.common.params.event.ParamChangeEventType;
import com.sdp.params.ParamViews.ChangeView;
import com.sdp.testsupport.audit.InMemoryAuditLogger;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.Test;

/** 提交变更的每一条规则。存取用内存里的（和连真库的跑同一套规矩，见 ParamChangeStoreContract）。 */
class ParamSubmitTest {

    /** 拿“把 k 调大”当例子的用例很多：最小回补批量先放到 10，给 k 留出余地（见 withBackfillBatchHeadroom 的说明）。 */
    private final ParamTestKit kit = new ParamTestKit().withBackfillBatchHeadroom();

    @Test
    void 安全审计员提交放宽k的变更_进入待复核_各项都记下来了() {
        LocalDateTime effectiveAt = kit.now().plusDays(8);
        ChangeView view = kit.as(AUDITOR, () -> kit.service.submit(kit.platform("disclosure.k", " 4 ", effectiveAt, 7)));

        ParamChange change = view.change();
        assertThat(change.status()).isEqualTo(ParamChangeStatus.IN_REVIEW);
        assertThat(change.changeNo()).isEqualTo("CHG-20261123-01");
        assertThat(change.paramType()).isEqualTo(PlatformParams.CHANGE_TYPE);
        assertThat(change.objectKey()).isEqualTo("disclosure.k");
        assertThat(change.objectName()).isEqualTo("单元格最小贡献企业数");
        assertThat(change.beforeValue()).isEqualTo("5");
        assertThat(change.afterValue()).isEqualTo("4");
        assertThat(change.beforeLabel()).isEqualTo("5 家");
        assertThat(change.afterLabel()).isEqualTo("4 家");
        assertThat(change.direction()).isEqualTo(ChangeDirection.LOOSEN);
        assertThat(change.effectiveMode()).isEqualTo(EffectiveMode.AT_TIME);
        assertThat(change.effectiveAt()).isEqualTo(effectiveAt);
        assertThat(change.announceDays()).isEqualTo(7);
        assertThat(change.reviewRequired()).isTrue();
        assertThat(change.submitter().id()).isEqualTo(AUDITOR.userId());
        assertThat(change.submitter().account()).isEqualTo("op_auditor");
        assertThat(change.submittedAt()).isEqualTo(kit.now());
        assertThat(change.versionNo()).isNull();
        assertThat(view.submittedByMe()).isTrue();
        assertThat(view.canApprove()).isFalse();
        assertThat(view.canWithdraw()).isTrue();
        assertThat(view.canCancel()).isFalse();

        // 提交不改变生效的值
        assertThat(kit.effective.platform().find(PlatformParams.CHANGE_TYPE, "disclosure.k")).isEmpty();
        assertThat(kit.eventTypes()).containsExactly(ParamChangeEventType.SUBMITTED);
        assertThat(kit.events.get(0).submitterId()).isEqualTo(AUDITOR.userId());
        assertThat(kit.events.get(0).changeNo()).isEqualTo("CHG-20261123-01");
    }

    @Test
    void 提交留痕_先开始再成功_记的是后台参数变更_带对象和前后值() {
        kit.as(AUDITOR, () -> kit.service.submit(kit.platform("disclosure.k", "4", kit.now().plusDays(8), 7)));

        List<InMemoryAuditLogger.Row> rows = kit.audit.of(AuditAction.PARAM_CHANGE);
        assertThat(rows).extracting(InMemoryAuditLogger.Row::outcome)
                .containsExactly(AuditOutcome.STARTED, AuditOutcome.SUCCESS);
        InMemoryAuditLogger.Row row = rows.get(0);
        assertThat(row.actor().userId()).isEqualTo(AUDITOR.userId());
        assertThat(row.event().objectType()).isEqualTo(PlatformParams.CHANGE_TYPE);
        assertThat(row.event().objectId()).isEqualTo("disclosure.k");
        assertThat(row.event().summary()).isEqualTo("提交变更：平台参数“单元格最小贡献企业数”");
        assertThat(row.event().reason()).isEqualTo("测试用的变更原因");
        assertThat(row.event().before().asMap()).containsEntry("content", "5");
        assertThat(row.event().after().asMap()).containsEntry("content", "4").containsEntry("status", "IN_REVIEW")
                .containsEntry("direction", "LOOSEN");
    }

    @Test
    void 留痕写不进去_变更不提交() {
        kit.audit.failWrites(true);
        kit.rejected(AUDITOR, () -> kit.service.submit(kit.platform("disclosure.k", "4", kit.now().plusDays(8), 7)),
                AuditErrorCode.AUDIT_WRITE_FAILED);
        assertThat(kit.changes.findInFlight(PlatformParams.CHANGE_TYPE, "disclosure.k")).isEmpty();
        assertThat(kit.events).isEmpty();
    }

    @Test
    void 申请编号按天顺着排_两个类型各排各的() {
        ChangeView first = kit.as(AUDITOR, () -> kit.service.submit(kit.platformNow("disclosure.k", "6")));
        ChangeView second = kit.as(AUDITOR, () -> kit.service.submit(kit.platformNow("disclosure.nMin", "25")));
        ChangeView rule = kit.as(OPERATOR, () -> kit.service.submit(kit.gateRule("{\"open\":true}")));
        kit.clock.set(ParamTestKit.START.plusDays(1));
        ChangeView nextDay = kit.as(AUDITOR, () -> kit.service.submit(kit.platformNow("price.kPrice", "9")));

        assertThat(first.change().changeNo()).isEqualTo("CHG-20261123-01");
        assertThat(second.change().changeNo()).isEqualTo("CHG-20261123-02");
        assertThat(rule.change().changeNo()).isEqualTo("TGR-20261123-01");
        assertThat(nextDay.change().changeNo()).isEqualTo("CHG-20261124-01");
    }

    // ---------------------------------------------------------------- 谁能提交

    @Test
    void 每个参数_能不能提交和权限矩阵逐格一致() {
        List<CurrentUser> users = List.of(OPERATOR, MASTER, QUALITY, FINANCE, AUDITOR, SUPER);
        List<Role> roles = List.of(Role.OP_OPERATOR, Role.OP_MASTER, Role.OP_QUALITY, Role.OP_FINANCE,
                Role.OP_AUDITOR, Role.OP_SUPER);
        int allowed = 0;
        int denied = 0;
        for (ParamDefinition definition : PlatformParams.all()) {
            String value = anotherValue(definition);
            if (value == null) {
                continue;
            }
            for (int i = 0; i < users.size(); i++) {
                ParamTestKit fresh = new ParamTestKit().withBackfillBatchHeadroom();
                CurrentUser user = users.get(i);
                boolean expected = RolePermissions.permits(List.of(roles.get(i)), definition.feature(),
                        AccessLevel.OPERATE, FeatureAction.ANY);
                SubmitCommand command = fresh.platform(definition.code(), value, fresh.now().plusDays(30), null);
                if (expected) {
                    ChangeView view = fresh.as(user, () -> fresh.service.submit(command));
                    assertThat(view.change().status()).as(definition.code() + " 由 " + user.account() + " 提交")
                            .isEqualTo(definition.reviewRequired() ? ParamChangeStatus.IN_REVIEW
                                    : ParamChangeStatus.PENDING_EFFECTIVE);
                    allowed++;
                } else {
                    fresh.rejected(user, () -> fresh.service.submit(command), CommonErrorCode.FORBIDDEN);
                    assertThat(fresh.changes.findInFlight(PlatformParams.CHANGE_TYPE, definition.code()))
                            .as(definition.code() + " 被 " + user.account() + " 提交应当被拒绝").isEmpty();
                    assertThat(fresh.audit.rows()).isEmpty();
                    denied++;
                }
            }
        }
        // 60 个能改出不同值的参数（达标周期只有一个选项），每个 6 个角色。
        // T-M4-25 登记了“品名以下查询的整周期”的全平台默认值，比原来多一个
        assertThat(allowed + denied).isEqualTo(60 * 6);
        assertThat(allowed).isEqualTo(60 * 2);
    }

    @Test
    void 披露参数_运营只读不能提交_安全审计员和超级管理员能() {
        SubmitCommand command = kit.platform("disclosure.k", "6", kit.now().plusDays(1), 0);
        kit.rejected(OPERATOR, () -> kit.service.submit(command), CommonErrorCode.FORBIDDEN);
        kit.rejected(MASTER, () -> kit.service.submit(command), CommonErrorCode.FORBIDDEN);
        kit.rejected(QUALITY, () -> kit.service.submit(command), CommonErrorCode.FORBIDDEN);
        kit.rejected(FINANCE, () -> kit.service.submit(command), CommonErrorCode.FORBIDDEN);
        assertThat(kit.as(SUPER, () -> kit.service.submit(command)).change().status())
                .isEqualTo(ParamChangeStatus.IN_REVIEW);
    }

    @Test
    void 不是平台运营后台的人_没登录的人_都不能提交() {
        SubmitCommand command = kit.platformNow("disclosure.k", "6");
        kit.rejected(UPSTREAM_ADMIN, () -> kit.service.submit(command), CommonErrorCode.FORBIDDEN);
        kit.rejected(DOWNSTREAM_ADMIN, () -> kit.service.submit(command), CommonErrorCode.FORBIDDEN);
        assertThatThrownBy(() -> kit.service.submit(command)).isInstanceOf(BizException.class)
                .extracting(error -> ((BizException) error).errorCode()).isEqualTo(CommonErrorCode.UNAUTHENTICATED);
        assertThat(kit.audit.rows()).isEmpty();
    }

    @Test
    void 带限定的格子_提交要申请这个动作_只有复核动作的人不能提交() {
        // 价格数据管控：运营是“●（申请）”，安全审计员是“●（复核）”，数据质量专员是“●（隔离处置）”
        SubmitCommand command = kit.gateRule("{\"open\":true}");
        kit.rejected(AUDITOR, () -> kit.service.submit(command), CommonErrorCode.FORBIDDEN);
        kit.rejected(QUALITY, () -> kit.service.submit(command), CommonErrorCode.FORBIDDEN);
        kit.rejected(FINANCE, () -> kit.service.submit(command), CommonErrorCode.FORBIDDEN);
        ChangeView view = kit.as(OPERATOR, () -> kit.service.submit(command));
        assertThat(view.change().status()).isEqualTo(ParamChangeStatus.IN_REVIEW);
        assertThat(view.change().beforeValue()).isNull();
        assertThat(view.change().direction()).isEqualTo(ChangeDirection.ADJUST);
    }

    // ---------------------------------------------------------------- 内容

    @Test
    void 没有这个变更类型_没有这个参数() {
        kit.rejected(AUDITOR, () -> kit.service.submit(new SubmitCommand("NO_SUCH_TYPE", "x", "1", "原因",
                EffectiveMode.ON_APPROVAL, null, null)), ParamErrorCode.UNKNOWN_OBJECT);
        kit.rejected(AUDITOR, () -> kit.service.submit(kit.platformNow("disclosure.noSuch", "1")),
                ParamErrorCode.UNKNOWN_OBJECT);
        kit.rejected(AUDITOR, () -> kit.service.submit(kit.platformNow("x".repeat(65), "1")),
                ParamErrorCode.UNKNOWN_OBJECT);
        kit.rejected(AUDITOR, () -> kit.service.submit(kit.platformNow(" ", "1")),
                CommonErrorCode.REQUIRED_FIELD_MISSING);
        kit.rejected(OPERATOR, () -> kit.service.submit(new SubmitCommand(ParamTestKit.GateRule.CODE, "other", "{}",
                "原因", EffectiveMode.ON_APPROVAL, null, null)), ParamErrorCode.UNKNOWN_OBJECT);
    }

    @Test
    void 取值不合类型或范围的拒绝_说明里带着允许的范围() {
        for (String bad : List.of("2", "51", "abc", "5.5", "")) {
            BizException error = kit.rejected(AUDITOR,
                    () -> kit.service.submit(kit.platformNow("disclosure.k", bad)), ParamErrorCode.VALUE_INVALID);
            assertThat(error.getMessage()).as(bad).isNotBlank();
        }
        assertThat(kit.rejected(AUDITOR, () -> kit.service.submit(kit.platformNow("disclosure.k", "2")),
                ParamErrorCode.VALUE_INVALID).getMessage()).contains("3 到 50");
        kit.rejected(AUDITOR, () -> kit.service.submit(kit.platformNow("disclosure.finestTime", "HOUR")),
                ParamErrorCode.VALUE_INVALID);
        kit.rejected(OPERATOR, () -> kit.service.submit(kit.platformNow("compliance.cutoffTime", "11:00")),
                ParamErrorCode.VALUE_INVALID);
        kit.rejected(AUDITOR, () -> kit.service.submit(kit.platformNow("disclosure.contributorBands", "10,5")),
                ParamErrorCode.VALUE_INVALID);
        kit.rejected(OPERATOR, () -> kit.service.submit(kit.gateRule("不是 JSON")), ParamErrorCode.VALUE_INVALID);
        kit.rejected(OPERATOR, () -> kit.service.submit(kit.gateRule("{" + "x".repeat(ParamChangeService.MAX_VALUE))),
                ParamErrorCode.VALUE_INVALID);
        assertThat(kit.audit.rows()).isEmpty();
    }

    /** 一条把 k 调大、关闭提前公告的变更，内容、原因、生效方式由用例给。 */
    private static SubmitCommand tightenK(String value, String reason, EffectiveMode mode) {
        return new SubmitCommand(PlatformParams.CHANGE_TYPE, "disclosure.k", value, reason, mode, null, null,
                ParamTestKit.ANNOUNCE_OFF_REASON, true);
    }

    @Test
    void 原因必填_太长的拒绝_内容和生效方式必填() {
        kit.rejected(AUDITOR, () -> kit.service.submit(tightenK("6", " ", EffectiveMode.ON_APPROVAL)),
                CommonErrorCode.REQUIRED_FIELD_MISSING);
        kit.rejected(AUDITOR, () -> kit.service.submit(tightenK("6", null, EffectiveMode.ON_APPROVAL)),
                CommonErrorCode.REQUIRED_FIELD_MISSING);
        kit.rejected(AUDITOR, () -> kit.service.submit(tightenK("6", "因".repeat(501), EffectiveMode.ON_APPROVAL)),
                CommonErrorCode.INVALID_FIELD_FORMAT);
        kit.rejected(AUDITOR, () -> kit.service.submit(tightenK(null, "原因", EffectiveMode.ON_APPROVAL)),
                CommonErrorCode.REQUIRED_FIELD_MISSING);
        kit.rejected(AUDITOR, () -> kit.service.submit(tightenK("6", "原因", null)),
                CommonErrorCode.REQUIRED_FIELD_MISSING);
        ChangeView ok = kit.as(AUDITOR, () -> kit.service.submit(
                tightenK("6", "  " + "因".repeat(500) + "  ", EffectiveMode.ON_APPROVAL)));
        assertThat(ok.change().reason()).hasSize(500);
    }

    @Test
    void 新值和现行值一样的拒绝_写法不同但是同一个值也算一样() {
        kit.rejected(AUDITOR, () -> kit.service.submit(kit.platformNow("disclosure.k", "5")),
                ParamErrorCode.VALUE_UNCHANGED);
        kit.rejected(AUDITOR, () -> kit.service.submit(kit.platformNow("disclosure.k", " 5 ")),
                ParamErrorCode.VALUE_UNCHANGED);
        kit.rejected(QUALITY, () -> kit.service.submit(kit.platformNow("ingest.outerDiameterToleranceMm", "0.50")),
                ParamErrorCode.VALUE_UNCHANGED);
    }

    // ---------------------------------------------------------------- 生效时间和公告

    @Test
    void 指定时间生效_时间必填_要晚于现在_最晚一年以后() {
        kit.rejected(AUDITOR, () -> kit.service.submit(kit.platform("disclosure.k", "6", null, 0)),
                ParamErrorCode.EFFECTIVE_TIME_INVALID);
        kit.rejected(AUDITOR, () -> kit.service.submit(kit.platform("disclosure.k", "6", kit.now(), 0)),
                ParamErrorCode.EFFECTIVE_TIME_INVALID);
        kit.rejected(AUDITOR, () -> kit.service.submit(kit.platform("disclosure.k", "6", kit.now().minusDays(1), 0)),
                ParamErrorCode.EFFECTIVE_TIME_INVALID);
        kit.rejected(AUDITOR, () -> kit.service.submit(kit.platform("disclosure.k", "6", kit.now().plusDays(367), 0)),
                ParamErrorCode.EFFECTIVE_TIME_INVALID);
        assertThat(kit.as(AUDITOR,
                () -> kit.service.submit(kit.platform("disclosure.k", "6", kit.now().plusSeconds(1), 0)))
                .change().effectiveAt()).isEqualTo(kit.now().plusSeconds(1));
    }

    @Test
    void 复核通过后即生效_不能填生效时间_生效时间到复核时才定() {
        kit.rejected(AUDITOR, () -> kit.service.submit(new SubmitCommand(PlatformParams.CHANGE_TYPE, "disclosure.k",
                "6", "原因", EffectiveMode.ON_APPROVAL, kit.now().plusDays(1), null)),
                ParamErrorCode.EFFECTIVE_TIME_INVALID);
        ChangeView view = kit.as(AUDITOR, () -> kit.service.submit(kit.platformNow("disclosure.k", "6")));
        assertThat(view.change().effectiveAt()).isNull();
        assertThat(view.change().announceDays()).isZero();
    }

    @Test
    void 放宽披露的变更_至少提前七天公告_生效时间要在公告期之后() {
        // 天数不够
        kit.rejected(AUDITOR, () -> kit.service.submit(kit.platform("disclosure.k", "4", kit.now().plusDays(30), 6)),
                ParamErrorCode.ANNOUNCE_DAYS_INSUFFICIENT);
        // 天数填 0 不是“不公告”的填法，直接按格式不对拒绝；放宽类也不能关闭公告
        kit.rejected(AUDITOR, () -> kit.service.submit(kit.platform("disclosure.k", "4", kit.now().plusDays(30), 0)),
                CommonErrorCode.INVALID_FIELD_FORMAT);
        assertThat(kit.rejected(AUDITOR, () -> kit.service.submit(new SubmitCommand(PlatformParams.CHANGE_TYPE,
                "disclosure.k", "4", "原因", EffectiveMode.AT_TIME, kit.now().plusDays(30), null, "想快一点", true)),
                ParamErrorCode.ANNOUNCE_DAYS_INSUFFICIENT).getMessage())
                .isEqualTo("只有收紧类的变更可以关闭提前公告，这条变更至少要提前 7 天公告");
        // 天数够了，但生效时间在公告期满之前
        kit.rejected(AUDITOR, () -> kit.service.submit(
                kit.platform("disclosure.k", "4", kit.now().plusDays(7).minusSeconds(1), 7)),
                ParamErrorCode.EFFECTIVE_TIME_INVALID);
        // 放宽不能“复核通过后即生效”
        kit.rejected(AUDITOR, () -> kit.service.submit(kit.platformNow("disclosure.k", "4")),
                ParamErrorCode.EFFECTIVE_TIME_INVALID);
        // 不填天数时取最少的天数
        ChangeView view = kit.as(AUDITOR,
                () -> kit.service.submit(kit.platform("disclosure.k", "4", kit.now().plusDays(7), null)));
        assertThat(view.change().announceDays()).isEqualTo(PlatformParams.LOOSEN_ANNOUNCE_MIN_DAYS);
        assertThat(view.change().direction()).isEqualTo(ChangeDirection.LOOSEN);
    }

    @Test
    void 收紧披露的变更_默认提前七天公告_天数可以改_关闭公告要填原因() {
        // 什么都不填：提前 7 天，所以要指定生效时间，并且在 7 天以后（细的规则见 ParamAnnounceTest）
        ChangeView byDefault = kit.as(AUDITOR, () -> kit.service.submit(new SubmitCommand(PlatformParams.CHANGE_TYPE,
                "disclosure.k", "6", "原因", EffectiveMode.AT_TIME, kit.now().plusDays(7), null)));
        assertThat(byDefault.change().direction()).isEqualTo(ChangeDirection.TIGHTEN);
        assertThat(byDefault.change().announceDays()).isEqualTo(PlatformParams.TIGHTEN_ANNOUNCE_DEFAULT_DAYS);
        assertThat(byDefault.change().announceOff()).isFalse();

        ChangeView announced = kit.as(AUDITOR,
                () -> kit.service.submit(kit.platform("disclosure.nMin", "25", kit.now().plusDays(3), 3)));
        assertThat(announced.change().announceDays()).isEqualTo(3);

        // 关闭了公告的可以复核通过后即生效
        ChangeView off = kit.as(AUDITOR, () -> kit.service.submit(kit.platformNow("disclosure.dominance1", "45")));
        assertThat(off.change().direction()).isEqualTo(ChangeDirection.TIGHTEN);
        assertThat(off.change().announceDays()).isZero();
        assertThat(off.change().announceOff()).isTrue();
        assertThat(off.change().announceOffReason()).isEqualTo(ParamTestKit.ANNOUNCE_OFF_REASON);
    }

    @Test
    void 说不清是放宽还是收紧的披露变更_按放宽对待() {
        // 改展示区间：说不清方向
        kit.rejected(AUDITOR, () -> kit.service.submit(kit.platformNow("disclosure.contributorBands", "5,10,30,50")),
                ParamErrorCode.EFFECTIVE_TIME_INVALID);
        ChangeView view = kit.as(AUDITOR, () -> kit.service.submit(
                kit.platform("disclosure.contributorBands", "5,10,30,50", kit.now().plusDays(7), null)));
        assertThat(view.change().direction()).isEqualTo(ChangeDirection.ADJUST);
        assertThat(view.change().announceDays()).isEqualTo(7);
    }

    @Test
    void 公告天数的范围_不公告的参数不能填公告天数() {
        kit.rejected(AUDITOR, () -> kit.service.submit(kit.platform("disclosure.k", "6", kit.now().plusDays(100), 61)),
                CommonErrorCode.INVALID_FIELD_FORMAT);
        kit.rejected(AUDITOR, () -> kit.service.submit(kit.platform("disclosure.k", "6", kit.now().plusDays(100), -1)),
                CommonErrorCode.INVALID_FIELD_FORMAT);
        // 达标参数不公告
        kit.rejected(OPERATOR, () -> kit.service.submit(
                kit.platform("compliance.timelinessThreshold", "75", kit.now().plusDays(10), 5)),
                CommonErrorCode.INVALID_FIELD_FORMAT);
        assertThat(kit.as(OPERATOR, () -> kit.service.submit(
                kit.platform("compliance.timelinessThreshold", "75", kit.now().plusDays(10), 0)))
                .change().announceDays()).isZero();
    }

    // ---------------------------------------------------------------- 在途和约束

    @Test
    void 同一个参数同时只能有一条在途的变更_结束以后才能再提交() {
        ChangeView first = kit.as(AUDITOR, () -> kit.service.submit(kit.platformNow("disclosure.k", "6")));
        kit.rejected(AUDITOR, () -> kit.service.submit(kit.platformNow("disclosure.k", "7")),
                ParamErrorCode.CHANGE_IN_FLIGHT);
        kit.rejected(SUPER, () -> kit.service.submit(kit.platformNow("disclosure.k", "7")),
                ParamErrorCode.CHANGE_IN_FLIGHT);
        // 别的参数不受影响
        kit.as(AUDITOR, () -> kit.service.submit(kit.platformNow("disclosure.nMin", "25")));

        kit.as(SUPER, () -> kit.service.reject(first.change().changeId(), "先不改"));
        ChangeView again = kit.as(AUDITOR, () -> kit.service.submit(kit.platformNow("disclosure.k", "7")));
        assertThat(again.change().status()).isEqualTo(ParamChangeStatus.IN_REVIEW);
    }

    @Test
    void 待生效的变更也占着_到它生效或者撤销为止() {
        ChangeView first = kit.as(AUDITOR,
                () -> kit.service.submit(kit.platform("disclosure.k", "6", kit.now().plusDays(2), 0)));
        kit.as(SUPER, () -> kit.service.approve(first.change().changeId(), null));
        kit.rejected(AUDITOR, () -> kit.service.submit(kit.platformNow("disclosure.k", "7")),
                ParamErrorCode.CHANGE_IN_FLIGHT);

        kit.clock.set(kit.now().plusDays(2));
        assertThat(kit.activator.activateDue()).isEqualTo(1);
        ChangeView next = kit.as(AUDITOR, () -> kit.service.submit(kit.platformNow("disclosure.k", "7")));
        assertThat(next.change().beforeValue()).isEqualTo("6");
    }

    @Test
    void 参数之间的约束_和相关参数现行的值冲突的拒绝() {
        // k 不能大于 N_min（20）
        assertThat(kit.rejected(AUDITOR, () -> kit.service.submit(kit.platformNow("disclosure.k", "21")),
                ParamErrorCode.CONSTRAINT_CONFLICT).getMessage()).contains("N_min");
        // k_价（8）不得低于 k：k 调到 9 不行，k_价调到 4 也不行
        kit.rejected(AUDITOR, () -> kit.service.submit(kit.platformNow("disclosure.k", "9")),
                ParamErrorCode.CONSTRAINT_CONFLICT);
        kit.rejected(AUDITOR, () -> kit.service.submit(kit.platform("price.kPrice", "4", kit.now().plusDays(7), 7)),
                ParamErrorCode.CONSTRAINT_CONFLICT);
        // 优势度 1 不能大于优势度 2
        kit.rejected(AUDITOR, () -> kit.service.submit(
                kit.platform("disclosure.dominance1", "85", kit.now().plusDays(7), 7)),
                ParamErrorCode.CONSTRAINT_CONFLICT);
        kit.rejected(AUDITOR, () -> kit.service.submit(kit.platformNow("price.dominance2", "40")),
                ParamErrorCode.CONSTRAINT_CONFLICT);
        assertThat(kit.audit.rows()).isEmpty();
    }

    @Test
    void 参数之间的约束_和相关参数在途的值冲突的也拒绝_不管哪一条先生效都不会出现违反约束的一组值() {
        // N_min 有一条在途的变更要改成 6（现行 20）
        kit.as(AUDITOR, () -> kit.service.submit(kit.platform("disclosure.nMin", "6", kit.now().plusDays(7), 7)));
        // k 改成 7：和现行的 N_min（20）不冲突，和在途的（6）冲突
        kit.rejected(SUPER, () -> kit.service.submit(kit.platformNow("disclosure.k", "7")),
                ParamErrorCode.CONSTRAINT_CONFLICT);
        // k 改成 6：两边都满足
        assertThat(kit.as(SUPER, () -> kit.service.submit(kit.platformNow("disclosure.k", "6"))).change().status())
                .isEqualTo(ParamChangeStatus.IN_REVIEW);
    }

    // ---------------------------------------------------------------- 不须复核的参数

    @Test
    void 不须复核的参数_提交后即生效的当场生效_没有待复核这一步() {
        ChangeView view = kit.as(QUALITY, () -> kit.service.submit(kit.platformNow("ingest.batchMaxRows", "2000")));

        assertThat(view.change().reviewRequired()).isFalse();
        assertThat(view.change().status()).isEqualTo(ParamChangeStatus.EFFECTIVE);
        assertThat(view.change().versionNo()).isEqualTo(1);
        assertThat(view.change().effectiveAt()).isEqualTo(kit.now());
        assertThat(view.change().reviewer()).isNull();
        assertThat(kit.effective.platform().find(PlatformParams.CHANGE_TYPE, "ingest.batchMaxRows").orElseThrow()
                .value()).isEqualTo("2000");
        // 没有“待复核”的事件
        assertThat(kit.eventTypes()).containsExactly(ParamChangeEventType.ACTIVATED);
        assertThat(kit.audit.rows()).extracting(row -> row.event().summary()).containsExactly(
                "提交不须复核的变更：平台参数“单次批量上限（行数）”", "提交不须复核的变更：平台参数“单次批量上限（行数）”",
                "变更到时间生效：平台参数“单次批量上限（行数）”", "变更到时间生效：平台参数“单次批量上限（行数）”");
    }

    @Test
    void 不须复核的参数_指定时间的_提交后是待生效_到时间才生效() {
        ChangeView view = kit.as(QUALITY,
                () -> kit.service.submit(kit.platform("ingest.batchMaxRows", "2000", kit.now().plusHours(2), null)));
        assertThat(view.change().status()).isEqualTo(ParamChangeStatus.PENDING_EFFECTIVE);
        assertThat(view.canCancel()).isTrue();
        assertThat(kit.effective.platform().find(PlatformParams.CHANGE_TYPE, "ingest.batchMaxRows")).isEmpty();
        assertThat(kit.activator.activateDue()).isZero();

        kit.clock.set(kit.now().plusHours(2));
        assertThat(kit.activator.activateDue()).isEqualTo(1);
        assertThat(kit.changes.find(view.change().changeId()).orElseThrow().status())
                .isEqualTo(ParamChangeStatus.EFFECTIVE);
    }

    @Test
    void 不须复核的变更_别人也不能去复核它() {
        ChangeView view = kit.as(QUALITY,
                () -> kit.service.submit(kit.platform("ingest.batchMaxRows", "2000", kit.now().plusHours(2), null)));
        kit.rejected(SUPER, () -> kit.service.approve(view.change().changeId(), null), CommonErrorCode.STATE_CONFLICT);
        kit.rejected(SUPER, () -> kit.service.reject(view.change().changeId(), "x"), CommonErrorCode.STATE_CONFLICT);
        kit.rejected(QUALITY, () -> kit.service.withdraw(view.change().changeId()), CommonErrorCode.STATE_CONFLICT);
    }

    @Test
    void 同一角色的另一个人提交的_互不相干() {
        kit.as(AUDITOR, () -> kit.service.submit(kit.platformNow("disclosure.k", "6")));
        ChangeView other = kit.as(AUDITOR_2, () -> kit.service.submit(kit.platformNow("disclosure.nMin", "25")));
        assertThat(other.change().submitter().id()).isEqualTo(AUDITOR_2.userId());
        assertThat(other.submittedByMe()).isTrue();
    }

    /** 给一个参数找一个和默认值不同、合法、不违反约束的取值；找不出来（只有一个选项）返回 null。 */
    static String anotherValue(ParamDefinition definition) {
        String current = definition.defaultValue();
        if (definition.type() == ParamValueType.CHOICE) {
            return definition.options().stream().map(ParamDefinition.Option::value)
                    .filter(value -> !value.equals(current)).findFirst().orElse(null);
        }
        if (definition.type() == ParamValueType.TIME) {
            return "07:30";
        }
        if (definition.type() == ParamValueType.DECIMAL) {
            return "1";
        }
        if (definition.type() == ParamValueType.INT_LIST) {
            // 把中间一项挪一格，顺序不变
            List<Integer> values = definition.asIntList(current);
            StringBuilder text = new StringBuilder();
            for (int i = 0; i < values.size(); i++) {
                text.append(i == 0 ? "" : ",").append(i == 0 ? values.get(0) + 1 : values.get(i));
            }
            return text.toString();
        }
        int value = Integer.parseInt(current);
        int max = Integer.parseInt(definition.max());
        // 往收紧也不违反约束的方向挪一格：k、优势度 1 这类“较小的一方”往下挪，其余往上挪
        boolean lowerSide = PlatformParams.constraints().stream().anyMatch(c -> c.lower().equals(definition));
        boolean upperSide = PlatformParams.constraints().stream().anyMatch(c -> c.upper().equals(definition));
        if (lowerSide && !upperSide) {
            return Integer.toString(value - 1);
        }
        return Integer.toString(value < max ? value + 1 : value - 1);
    }

    @Test
    void 当日序号_用掉的个数加一_撞了号重数还是它的就往后挪一个() {
        // 平常：重新数出来的比刚试过的大，照数出来的
        assertThat(ParamChangeService.nextSequence(0, 0)).isEqualTo(1);
        assertThat(ParamChangeService.nextSequence(5, 0)).isEqualTo(6);
        assertThat(ParamChangeService.nextSequence(6, 6)).isEqualTo(7);
        assertThat(ParamChangeService.nextSequence(9, 6)).isEqualTo(10);
        // 当日的序号中间有空号：用掉 3 个、04 已经有了，试 04 撞了以后重数还是 3，要挪到 05
        assertThat(ParamChangeService.nextSequence(3, 4)).isEqualTo(5);
        assertThat(ParamChangeService.nextSequence(3, 5)).isEqualTo(6);

        // 连起来走一遍：表里当天有 01、02、04 三条（03 是空号），再提交的一条拿到 05，下一条 06
        ParamChange template = kit.as(AUDITOR, () -> kit.service.submit(kit.platformNow("disclosure.nMin", "25")))
                .change();
        kit.changes.insert(template.toBuilder().changeId(9101L).changeNo("CHG-20261123-02")
                .objectKey("gap.a").build(), null);
        kit.changes.insert(template.toBuilder().changeId(9102L).changeNo("CHG-20261123-04")
                .objectKey("gap.b").build(), null);
        assertThat(kit.as(AUDITOR, () -> kit.service.submit(kit.platformNow("disclosure.dominance1", "45")))
                .change().changeNo()).isEqualTo("CHG-20261123-05");
        assertThat(kit.as(AUDITOR, () -> kit.service.submit(kit.platformNow("disclosure.dominance2", "65")))
                .change().changeNo()).isEqualTo("CHG-20261123-06");
    }
}
