package com.sdp.params;

import static com.sdp.params.ParamTestKit.AUDITOR;
import static com.sdp.params.ParamTestKit.FINANCE;
import static com.sdp.params.ParamTestKit.OPERATOR;
import static com.sdp.params.ParamTestKit.SUPER;
import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.common.error.CommonErrorCode;
import com.sdp.common.params.ChangeDirection;
import com.sdp.common.params.ParamDefinition;
import com.sdp.common.params.ParamErrorCode;
import com.sdp.common.params.ParamGroup;
import com.sdp.common.params.PlatformParams;
import com.sdp.params.ParamViews.ChangeView;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * “上卷保留成员数”登记进了参数中心（PRD 08 第 3.2 节、7.1 节，需求文档 21.21，业务方 2026-12-01 确认取 3）：
 * 整数，披露类，默认 3；调小是放宽（更少的成员也保留明细），按放宽类的流程提前公告；调大是收紧。
 * 取值范围 1 到 10 是开发自行定的（OQ-322），业务方没有给。上卷的计算什么时候读这个参数不在这一项里（T-M4-06）。
 */
class ParamRollupMinStandaloneTest {

    private static final String CODE = "disclosure.rollupMinStandalone";

    private final ParamTestKit kit = new ParamTestKit();

    @Test
    void 登记的样子_披露类_整数_默认三_范围一到十_须复核_要公告() {
        ParamDefinition definition = PlatformParams.DISCLOSURE_ROLLUP_MIN_STANDALONE;
        assertThat(definition.code()).isEqualTo(CODE);
        assertThat(PlatformParams.find(CODE)).contains(definition);
        assertThat(definition.group()).isEqualTo(ParamGroup.DISCLOSURE);
        assertThat(definition.name()).isEqualTo("上卷保留成员数");
        assertThat(definition.defaultValue()).isEqualTo("3");
        assertThat(definition.min()).isEqualTo("1");
        assertThat(definition.max()).isEqualTo("10");
        assertThat(definition.reviewRequired()).isTrue();
        // 取值是业务方确认过的，不是暂定值
        assertThat(definition.tentative()).isFalse();
        // 和别的披露参数排在一起：紧跟在最小回补批量后面
        List<ParamDefinition> all = PlatformParams.all();
        assertThat(all.indexOf(definition)).isEqualTo(all.indexOf(PlatformParams.DISCLOSURE_MIN_BACKFILL_BATCH) + 1);
        assertThat(kit.registry.require(PlatformParams.CHANGE_TYPE).announces(CODE)).isTrue();
    }

    @Test
    void 没登记的清单里不再有它_品名以下查询的整周期那一行后来由T_M4_25登记了() {
        // 这一轮（T-M0-12 返工）没有动“品名以下查询的整周期”那一行；T-M4-25 把它登记成了全平台默认值，也不在清单里了
        assertThat(PlatformParams.unregistered()).extracting(PlatformParams.Unregistered::row)
                .doesNotContain("上卷保留成员数").doesNotContain("品名以下查询的整周期");
        assertThat(PlatformParams.find("disclosure.wholePeriod")).isPresent();
    }

    @Test
    void 调小是放宽_至少提前七天公告_不能关闭公告_不能复核通过后即生效() {
        kit.rejected(AUDITOR, () -> kit.service.submit(kit.platformNow(CODE, "2")),
                ParamErrorCode.EFFECTIVE_TIME_INVALID);
        kit.rejected(AUDITOR, () -> kit.service.submit(kit.platform(CODE, "2", kit.now().plusDays(30), 6)),
                ParamErrorCode.ANNOUNCE_DAYS_INSUFFICIENT);
        kit.rejected(AUDITOR, () -> kit.service.submit(new SubmitCommand(PlatformParams.CHANGE_TYPE, CODE, "2",
                "原因", EffectiveMode.AT_TIME, kit.now().plusDays(30), null, "想快一点", true)),
                ParamErrorCode.ANNOUNCE_DAYS_INSUFFICIENT);

        ChangeView view = kit.as(AUDITOR,
                () -> kit.service.submit(kit.platform(CODE, "2", kit.now().plusDays(7), null)));
        assertThat(view.change().direction()).isEqualTo(ChangeDirection.LOOSEN);
        assertThat(view.change().announceDays()).isEqualTo(7);
        assertThat(view.change().beforeValue()).isEqualTo("3");
        assertThat(view.change().afterValue()).isEqualTo("2");
        assertThat(view.change().beforeLabel()).isEqualTo("3 个");
        assertThat(view.change().objectName()).isEqualTo("上卷保留成员数");
        assertThat(view.change().reviewRequired()).isTrue();
    }

    @Test
    void 调大是收紧_默认提前七天公告_可以关闭并填原因() {
        ChangeView byDefault = kit.as(AUDITOR, () -> kit.service.submit(new SubmitCommand(PlatformParams.CHANGE_TYPE,
                CODE, "4", "原因", EffectiveMode.AT_TIME, kit.now().plusDays(7), null)));
        assertThat(byDefault.change().direction()).isEqualTo(ChangeDirection.TIGHTEN);
        assertThat(byDefault.change().announceDays()).isEqualTo(7);
        kit.as(AUDITOR, () -> kit.service.withdraw(byDefault.change().changeId()));

        ChangeView off = kit.as(AUDITOR, () -> kit.service.submit(kit.platformNow(CODE, "4")));
        assertThat(off.change().announceOff()).isTrue();
    }

    @Test
    void 取值范围一到十_范围以外和不是整数的不收_和现行一样的不收() {
        kit.rejected(AUDITOR, () -> kit.service.submit(kit.platformNow(CODE, "0")), ParamErrorCode.VALUE_INVALID);
        kit.rejected(AUDITOR, () -> kit.service.submit(kit.platformNow(CODE, "11")), ParamErrorCode.VALUE_INVALID);
        kit.rejected(AUDITOR, () -> kit.service.submit(kit.platformNow(CODE, "2.5")), ParamErrorCode.VALUE_INVALID);
        kit.rejected(AUDITOR, () -> kit.service.submit(kit.platformNow(CODE, "3")), ParamErrorCode.VALUE_UNCHANGED);
        assertThat(kit.as(AUDITOR, () -> kit.service.submit(kit.platformNow(CODE, "10"))).change().afterLabel())
                .isEqualTo("10 个");
        kit.as(SUPER, () -> kit.service.reject(
                kit.changes.findInFlight(PlatformParams.CHANGE_TYPE, CODE).orElseThrow().changeId(), "清理"));
        assertThat(kit.as(AUDITOR, () -> kit.service.submit(kit.platform(CODE, "1", kit.now().plusDays(7), null)))
                .change().direction()).isEqualTo(ChangeDirection.LOOSEN);
    }

    @Test
    void 权限照别的披露参数_安全审计员和超级管理员能提交_提交人不能自己复核_复核通过到时间生效() {
        kit.rejected(OPERATOR, () -> kit.service.submit(kit.platformNow(CODE, "4")), CommonErrorCode.FORBIDDEN);
        kit.rejected(FINANCE, () -> kit.service.submit(kit.platformNow(CODE, "4")), CommonErrorCode.FORBIDDEN);

        long id = kit.as(AUDITOR, () -> kit.service.submit(kit.platform(CODE, "2", kit.now().plusDays(7), null)))
                .change().changeId();
        kit.rejected(AUDITOR, () -> kit.service.approve(id, null), ParamErrorCode.SELF_REVIEW_FORBIDDEN);
        kit.as(SUPER, () -> kit.service.approve(id, "同意"));
        // 没生效以前读到的还是默认值
        assertThat(kit.effective.platform().find(PlatformParams.CHANGE_TYPE, CODE)).isEmpty();

        kit.clock.set(kit.now().plusDays(7));
        assertThat(kit.activator.activateDue()).isEqualTo(1);
        assertThat(kit.effective.platform().find(PlatformParams.CHANGE_TYPE, CODE).orElseThrow().value())
                .isEqualTo("2");
        // 放宽类的公告在生效前 7 天发，这里就是提交的那天
        assertThat(kit.changes.find(id).orElseThrow().announceAt()).isEqualTo(ParamTestKit.START);
    }
}
