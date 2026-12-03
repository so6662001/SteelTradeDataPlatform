package com.sdp.params.disclosure;

import static com.sdp.params.ParamTestKit.AUDITOR;
import static com.sdp.params.ParamTestKit.AUDITOR_2;
import static com.sdp.params.ParamTestKit.OPERATOR;
import static com.sdp.params.ParamTestKit.SUPER;
import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.common.auth.Feature;
import com.sdp.common.params.ChangeDirection;
import com.sdp.common.params.ParamDefinition;
import com.sdp.common.params.ParamErrorCode;
import com.sdp.common.params.ParamGroup;
import com.sdp.common.params.PlatformParams;
import com.sdp.common.params.event.ParamNotice;
import com.sdp.common.error.CommonErrorCode;
import com.sdp.params.ParamChangeStatus;
import com.sdp.params.ParamTestKit;
import com.sdp.params.ParamViews.ChangeView;
import java.time.Duration;
import org.junit.jupiter.api.Test;

/**
 * V0.13 的两个回补参数（回补生效周期 disclosure.backfillFrequency、最小回补批量 disclosure.minBackfillBatch，T-M0-12 已登记）
 * 同样走版本、复核、生效前公告；最小回补批量不得小于 k（PV-134），两个参数一起改、分开改都校验得对。
 *
 * <p>需求文档 V0.14（业务方 2026-12-01 确认）把默认值改成了每旬 1 次和 5 家。最小回补批量的默认值现在等于 k，
 * 也等于取值范围的下限，往下没有余地，所以要看“调小”“k 往上调”的用例先用 {@link #raiseBatchTo10()} 把它收紧到 10
 * （就是 V0.13 的默认值），以后的步骤和原来一样；直接在默认值上做的用例在最后一节。
 *
 * <p>参数中心里一条变更只改一个参数，所以“一起改”是两条变更同时在途：后提交的那一条既要满足对方现行的值，
 * 也要满足对方在途的值，这样不管哪一条先生效，任何时刻生效的一组值都满足“最小回补批量不小于 k”。
 */
class BackfillParamsReviewTest {

    private static final String K = PlatformParams.DISCLOSURE_K.code();
    private static final String BATCH = PlatformParams.DISCLOSURE_MIN_BACKFILL_BATCH.code();
    private static final String FREQUENCY = PlatformParams.DISCLOSURE_BACKFILL_FREQUENCY.code();

    private final ParamTestKit kit = new ParamTestKit();

    private int effective(ParamDefinition definition) {
        return Integer.parseInt(kit.effective.platform().find(PlatformParams.CHANGE_TYPE, definition.code())
                .map(content -> content.value()).orElse(definition.defaultValue()));
    }

    private ChangeView approve(ChangeView submitted) {
        return kit.as(SUPER, () -> kit.service.approve(submitted.change().changeId(), "同意"));
    }

    /** 把最小回补批量从默认的 5 收紧到 10（收紧的复核通过后即生效），再把这一步留下的通知清掉。 */
    private void raiseBatchTo10() {
        assertThat(approve(kit.as(AUDITOR, () -> kit.service.submit(kit.platformNow(BATCH, "10")))).change().status())
                .isEqualTo(ParamChangeStatus.EFFECTIVE);
        assertThat(effective(PlatformParams.DISCLOSURE_MIN_BACKFILL_BATCH)).isEqualTo(10);
        kit.noticeDispatcher.dispatchPending();
        kit.notices.clear();
    }

    // ---------------------------------------------------------------- 登记的规矩

    @Test
    void 两个回补参数在披露参数一组里_须复核_要公告_归防反推参数管_默认值照需求() {
        for (ParamDefinition definition : new ParamDefinition[] {PlatformParams.DISCLOSURE_BACKFILL_FREQUENCY,
                PlatformParams.DISCLOSURE_MIN_BACKFILL_BATCH}) {
            assertThat(definition.group()).as(definition.code()).isEqualTo(ParamGroup.DISCLOSURE);
            assertThat(definition.reviewRequired()).as(definition.code()).isTrue();
            assertThat(definition.announce()).as(definition.code()).isTrue();
            assertThat(definition.feature()).as(definition.code()).isEqualTo(Feature.OP_PRIVACY_PARAMS);
            // 取值业务方已经确认（需求文档 V0.14）；生效日取哪一天、企业数怎么数这些口径仍待确认 N-89，
            // 整节的取值又都待确认 D-09，所以还标成暂定
            assertThat(definition.tentative()).as(definition.code()).isTrue();
        }
        assertThat(PlatformParams.DISCLOSURE_BACKFILL_FREQUENCY.defaultValue()).isEqualTo("TEN_DAY");
        assertThat(PlatformParams.DISCLOSURE_BACKFILL_FREQUENCY.options()).extracting(ParamDefinition.Option::value)
                .containsExactly("TEN_DAY", "MONTHLY", "QUARTERLY");
        assertThat(PlatformParams.DISCLOSURE_MIN_BACKFILL_BATCH.defaultValue()).isEqualTo("5");
        assertThat(PlatformParams.DISCLOSURE_MIN_BACKFILL_BATCH.defaultValue())
                .as("最小回补批量的默认值等于 k 的默认值").isEqualTo(PlatformParams.DISCLOSURE_K.defaultValue());
        assertThat(PlatformParams.constraints()).anySatisfy(constraint -> {
            assertThat(constraint.involves(PlatformParams.DISCLOSURE_K)).isTrue();
            assertThat(constraint.involves(PlatformParams.DISCLOSURE_MIN_BACKFILL_BATCH)).isTrue();
            assertThat(constraint.message()).isEqualTo("最小回补批量不能小于 k");
        });
    }

    // ---------------------------------------------------------------- 版本、复核、公告

    @Test
    void 最小回补批量_调小是放宽_要另一个人复核_提前七天公告_到时间生效_留版本() {
        raiseBatchTo10();
        // 放宽的不能复核通过后即生效，公告天数不能少于 7
        kit.rejected(AUDITOR, () -> kit.service.submit(kit.platformNow(BATCH, "8")),
                ParamErrorCode.EFFECTIVE_TIME_INVALID);
        kit.rejected(AUDITOR, () -> kit.service.submit(kit.platform(BATCH, "8", kit.now().plusDays(7), 6)),
                ParamErrorCode.ANNOUNCE_DAYS_INSUFFICIENT);
        // 运营只有查看权限
        kit.rejected(OPERATOR, () -> kit.service.submit(kit.platform(BATCH, "8", kit.now().plusDays(7), 7)),
                CommonErrorCode.FORBIDDEN);

        ChangeView submitted = kit.as(AUDITOR,
                () -> kit.service.submit(kit.platform(BATCH, "8", kit.now().plusDays(7), null)));
        assertThat(submitted.change().status()).isEqualTo(ParamChangeStatus.IN_REVIEW);
        assertThat(submitted.change().direction()).isEqualTo(ChangeDirection.LOOSEN);
        assertThat(submitted.change().announceDays()).isEqualTo(7);
        assertThat(submitted.change().reviewRequired()).isTrue();
        assertThat(kit.notices).extracting(ParamNotice::kind).containsExactly(ParamNotice.Kind.REVIEW_PENDING);

        // 提交人自己复核不了
        kit.rejected(AUDITOR, () -> kit.service.approve(submitted.change().changeId(), "自己复核"),
                ParamErrorCode.SELF_REVIEW_FORBIDDEN);
        ChangeView approved = kit.as(AUDITOR_2, () -> kit.service.approve(submitted.change().changeId(), "同意"));
        assertThat(approved.change().status()).isEqualTo(ParamChangeStatus.PENDING_EFFECTIVE);
        // 复核通过、进入待生效时记下公告，由定时任务发
        assertThat(kit.noticeDispatcher.dispatchPending()).isEqualTo(1);
        assertThat(kit.notices).extracting(ParamNotice::kind)
                .containsExactly(ParamNotice.Kind.REVIEW_PENDING, ParamNotice.Kind.ANNOUNCEMENT);
        assertThat(kit.notices.get(1).objectKey()).isEqualTo(BATCH);

        // 没到时间不生效
        assertThat(kit.activator.activateDue()).isZero();
        assertThat(effective(PlatformParams.DISCLOSURE_MIN_BACKFILL_BATCH)).isEqualTo(10);
        kit.clock.advance(Duration.ofDays(7));
        assertThat(kit.activator.activateDue()).isEqualTo(1);
        assertThat(effective(PlatformParams.DISCLOSURE_MIN_BACKFILL_BATCH)).isEqualTo(8);
        // 第 1 版是开头收紧到 10 的那一条，第 2 版是这一条；新的在前
        assertThat(kit.as(SUPER, () -> kit.service.versions(PlatformParams.CHANGE_TYPE, BATCH)))
                .extracting(version -> version.change().versionNo()).containsExactly(2, 1);
    }

    @Test
    void 最小回补批量_调大是收紧_可以复核通过后即生效_照样要复核() {
        ChangeView submitted = kit.as(AUDITOR, () -> kit.service.submit(kit.platformNow(BATCH, "15")));

        assertThat(submitted.change().direction()).isEqualTo(ChangeDirection.TIGHTEN);
        assertThat(submitted.change().status()).isEqualTo(ParamChangeStatus.IN_REVIEW);
        assertThat(effective(PlatformParams.DISCLOSURE_MIN_BACKFILL_BATCH)).isEqualTo(5);
        assertThat(approve(submitted).change().status()).isEqualTo(ParamChangeStatus.EFFECTIVE);
        assertThat(effective(PlatformParams.DISCLOSURE_MIN_BACKFILL_BATCH)).isEqualTo(15);
    }

    @Test
    void 回补生效周期_默认每旬_改成每月每季是收紧_往回改是放宽要提前公告() {
        // 默认每旬：改成每月是收紧，复核通过后即生效
        ChangeView toMonthly = kit.as(AUDITOR, () -> kit.service.submit(kit.platformNow(FREQUENCY, "MONTHLY")));
        assertThat(toMonthly.change().direction()).isEqualTo(ChangeDirection.TIGHTEN);
        assertThat(toMonthly.change().reviewRequired()).isTrue();
        assertThat(approve(toMonthly).change().status()).isEqualTo(ParamChangeStatus.EFFECTIVE);
        // 每月改成每季也是收紧
        ChangeView quarterly = kit.as(AUDITOR, () -> kit.service.submit(kit.platformNow(FREQUENCY, "QUARTERLY")));
        assertThat(quarterly.change().direction()).isEqualTo(ChangeDirection.TIGHTEN);
        assertThat(quarterly.change().reviewRequired()).isTrue();
        assertThat(approve(quarterly).change().status()).isEqualTo(ParamChangeStatus.EFFECTIVE);

        // 每季改回每月是放宽：不能复核通过后即生效，要提前七天公告
        kit.rejected(AUDITOR, () -> kit.service.submit(kit.platformNow(FREQUENCY, "MONTHLY")),
                ParamErrorCode.EFFECTIVE_TIME_INVALID);
        ChangeView monthly = kit.as(AUDITOR,
                () -> kit.service.submit(kit.platform(FREQUENCY, "MONTHLY", kit.now().plusDays(7), null)));
        assertThat(monthly.change().direction()).isEqualTo(ChangeDirection.LOOSEN);
        assertThat(monthly.change().announceDays()).isEqualTo(7);
        kit.as(SUPER, () -> kit.service.reject(monthly.change().changeId(), "先不改回去"));
        // 每季改回每旬同样是放宽
        kit.rejected(AUDITOR, () -> kit.service.submit(kit.platformNow(FREQUENCY, "TEN_DAY")),
                ParamErrorCode.EFFECTIVE_TIME_INVALID);
        ChangeView tenDay = kit.as(AUDITOR,
                () -> kit.service.submit(kit.platform(FREQUENCY, "TEN_DAY", kit.now().plusDays(7), null)));
        assertThat(tenDay.change().direction()).isEqualTo(ChangeDirection.LOOSEN);
        assertThat(tenDay.change().announceDays()).isEqualTo(7);
        kit.as(SUPER, () -> kit.service.reject(tenDay.change().changeId(), "先不改回去"));
        // 选项以外的写法不收：不提供每周，也不能到每日
        kit.rejected(AUDITOR, () -> kit.service.submit(kit.platformNow(FREQUENCY, "WEEKLY")),
                ParamErrorCode.VALUE_INVALID);
        kit.rejected(AUDITOR, () -> kit.service.submit(kit.platformNow(FREQUENCY, "DAILY")),
                ParamErrorCode.VALUE_INVALID);
    }

    @Test
    void 最小回补批量的取值范围_五到五十() {
        kit.rejected(AUDITOR, () -> kit.service.submit(kit.platformNow(BATCH, "51")), ParamErrorCode.VALUE_INVALID);
        kit.rejected(AUDITOR, () -> kit.service.submit(kit.platform(BATCH, "4", kit.now().plusDays(7), 7)),
                ParamErrorCode.VALUE_INVALID);
        kit.rejected(AUDITOR, () -> kit.service.submit(kit.platformNow(BATCH, "十")), ParamErrorCode.VALUE_INVALID);
    }

    // ---------------------------------------------------------------- 最小回补批量不得小于 k

    @Test
    void 分开改_最小回补批量不能调到比现行的k小_正好等于k可以() {
        raiseBatchTo10();
        // k 现行 5：最小回补批量不能小于 5。取值范围的下限也是 5，所以先把 k 收紧到 8 再看
        approve(kit.as(AUDITOR, () -> kit.service.submit(kit.platformNow(K, "8"))));
        assertThat(effective(PlatformParams.DISCLOSURE_K)).isEqualTo(8);

        assertThat(kit.rejected(AUDITOR,
                () -> kit.service.submit(kit.platform(BATCH, "7", kit.now().plusDays(7), 7)),
                ParamErrorCode.CONSTRAINT_CONFLICT).getMessage()).isEqualTo("最小回补批量不能小于 k");
        assertThat(kit.as(AUDITOR, () -> kit.service.submit(kit.platform(BATCH, "8", kit.now().plusDays(7), 7)))
                .change().status()).isEqualTo(ParamChangeStatus.IN_REVIEW);
    }

    @Test
    void 分开改_k不能调到比现行的最小回补批量大_正好等于可以() {
        raiseBatchTo10();
        // 最小回补批量现行 10；k_价现行 8，先调到 12 免得它先拦住
        approve(kit.as(AUDITOR, () -> kit.service.submit(kit.platformNow("price.kPrice", "12"))));

        assertThat(kit.rejected(AUDITOR, () -> kit.service.submit(kit.platformNow(K, "11")),
                ParamErrorCode.CONSTRAINT_CONFLICT).getMessage())
                .isEqualTo("最小回补批量不能小于 k。可以用“一起改”，在一张变更单里把 k 和 k_价、最小回补批量一起调大");
        assertThat(approve(kit.as(AUDITOR, () -> kit.service.submit(kit.platformNow(K, "10")))).change().status())
                .isEqualTo(ParamChangeStatus.EFFECTIVE);
        assertThat(effective(PlatformParams.DISCLOSURE_K)).isEqualTo(10);
        assertThat(effective(PlatformParams.DISCLOSURE_MIN_BACKFILL_BATCH)).isEqualTo(10);
    }

    @Test
    void 分开改_先把最小回补批量调大生效_再调k_按新的最小回补批量校验() {
        approve(kit.as(AUDITOR, () -> kit.service.submit(kit.platformNow("price.kPrice", "20"))));
        approve(kit.as(AUDITOR, () -> kit.service.submit(kit.platformNow(BATCH, "15"))));

        kit.rejected(AUDITOR, () -> kit.service.submit(kit.platformNow(K, "16")), ParamErrorCode.CONSTRAINT_CONFLICT);
        assertThat(approve(kit.as(AUDITOR, () -> kit.service.submit(kit.platformNow(K, "15")))).change().status())
                .isEqualTo(ParamChangeStatus.EFFECTIVE);
        // 现在 k 是 15：最小回补批量不能再调回 10
        kit.rejected(AUDITOR, () -> kit.service.submit(kit.platform(BATCH, "10", kit.now().plusDays(7), 7)),
                ParamErrorCode.CONSTRAINT_CONFLICT);
    }

    @Test
    void 一起改_k有一条在途的变更时_最小回补批量要同时满足k现行的值和在途的值() {
        raiseBatchTo10();
        // k 在途：5 改成 8（收紧，待复核）
        ChangeView kChange = kit.as(AUDITOR, () -> kit.service.submit(kit.platform(K, "8", kit.now().plusDays(3), 0)));

        // 最小回补批量改成 7：和现行的 k（5）不冲突，和在途的 k（8）冲突
        assertThat(kit.rejected(SUPER, () -> kit.service.submit(kit.platform(BATCH, "7", kit.now().plusDays(7), 7)),
                ParamErrorCode.CONSTRAINT_CONFLICT).getMessage()).isEqualTo("最小回补批量不能小于 k");
        // 改成 8：两边都满足
        ChangeView batchChange = kit.as(SUPER,
                () -> kit.service.submit(kit.platform(BATCH, "8", kit.now().plusDays(7), 7)));
        assertThat(batchChange.change().status()).isEqualTo(ParamChangeStatus.IN_REVIEW);

        // 两条各由另一个人复核，先后生效：任何时刻生效的一组值都满足约束
        kit.as(SUPER, () -> kit.service.approve(kChange.change().changeId(), "同意"));
        kit.as(AUDITOR, () -> kit.service.approve(batchChange.change().changeId(), "同意"));
        kit.clock.advance(Duration.ofDays(3));
        assertThat(kit.activator.activateDue()).isEqualTo(1);
        assertThat(effective(PlatformParams.DISCLOSURE_K)).isEqualTo(8);
        assertThat(effective(PlatformParams.DISCLOSURE_MIN_BACKFILL_BATCH)).isEqualTo(10);
        kit.clock.advance(Duration.ofDays(4));
        assertThat(kit.activator.activateDue()).isEqualTo(1);
        assertThat(effective(PlatformParams.DISCLOSURE_K)).isEqualTo(8);
        assertThat(effective(PlatformParams.DISCLOSURE_MIN_BACKFILL_BATCH)).isEqualTo(8);
    }

    @Test
    void 一起改_最小回补批量有一条在途的变更时_k要同时满足它现行的值和在途的值() {
        raiseBatchTo10();
        approve(kit.as(AUDITOR, () -> kit.service.submit(kit.platformNow("price.kPrice", "12"))));
        // 最小回补批量在途：10 改成 7（放宽，待复核）
        kit.as(AUDITOR, () -> kit.service.submit(kit.platform(BATCH, "7", kit.now().plusDays(7), 7)));

        // k 改成 8：和现行的最小回补批量（10）不冲突，和在途的（7）冲突
        kit.rejected(SUPER, () -> kit.service.submit(kit.platformNow(K, "8")), ParamErrorCode.CONSTRAINT_CONFLICT);
        // k 改成 7：两边都满足
        assertThat(kit.as(SUPER, () -> kit.service.submit(kit.platformNow(K, "7"))).change().status())
                .isEqualTo(ParamChangeStatus.IN_REVIEW);
    }

    @Test
    void 一起改_最小回补批量在途的值更大时_k也不能超过它现行的值() {
        raiseBatchTo10();
        approve(kit.as(AUDITOR, () -> kit.service.submit(kit.platformNow("price.kPrice", "20"))));
        // 最小回补批量在途：10 改成 20（收紧，待复核），还没有生效
        kit.as(AUDITOR, () -> kit.service.submit(kit.platformNow(BATCH, "20")));

        // k 改成 12：满足在途的 20，但现行的还是 10，在途的那条生效之前会出现 k 12、最小回补批量 10
        kit.rejected(SUPER, () -> kit.service.submit(kit.platformNow(K, "12")), ParamErrorCode.CONSTRAINT_CONFLICT);
    }

    @Test
    void 复核时再查一遍_提交以后k先生效变大了的_最小回补批量的变更通不过() {
        raiseBatchTo10();
        // 先提交最小回补批量 10 改 6（当时 k 是 5，没有在途的 k）
        ChangeView batchChange = kit.as(AUDITOR,
                () -> kit.service.submit(kit.platform(BATCH, "6", kit.now().plusDays(7), 7)));
        // 这时再提交 k 改 6：和在途的最小回补批量 6 不冲突，提交、复核、当场生效
        approve(kit.as(AUDITOR_2, () -> kit.service.submit(kit.platformNow(K, "6"))));
        assertThat(effective(PlatformParams.DISCLOSURE_K)).isEqualTo(6);
        // 再想把 k 调到 7：和在途的最小回补批量 6 冲突
        kit.rejected(AUDITOR_2, () -> kit.service.submit(kit.platformNow(K, "7")),
                ParamErrorCode.CONSTRAINT_CONFLICT);

        // 最小回补批量那条复核时照现在的 k（6）再查：6 不小于 6，通得过
        assertThat(approve(batchChange).change().status()).isEqualTo(ParamChangeStatus.PENDING_EFFECTIVE);
    }

    // ---------------------------------------------------------------- 直接在 V0.14 的默认值上（每旬、5 家）

    @Test
    void 默认值下_最小回补批量等于k_k不能单独调大_先把最小回补批量调大才行() {
        assertThat(effective(PlatformParams.DISCLOSURE_K)).isEqualTo(5);
        assertThat(effective(PlatformParams.DISCLOSURE_MIN_BACKFILL_BATCH)).isEqualTo(5);

        // k 单独收紧到 6：最小回补批量还是 5，比 k 小了，不收
        assertThat(kit.rejected(AUDITOR, () -> kit.service.submit(kit.platformNow(K, "6")),
                ParamErrorCode.CONSTRAINT_CONFLICT).getMessage())
                .isEqualTo("最小回补批量不能小于 k。可以用“一起改”，在一张变更单里把 k 和 k_价、最小回补批量一起调大");
        // 先把最小回补批量收紧到 6 并生效，k 才能到 6；再往上的 7 又不行
        approve(kit.as(AUDITOR, () -> kit.service.submit(kit.platformNow(BATCH, "6"))));
        assertThat(approve(kit.as(AUDITOR, () -> kit.service.submit(kit.platformNow(K, "6")))).change().status())
                .isEqualTo(ParamChangeStatus.EFFECTIVE);
        kit.rejected(AUDITOR, () -> kit.service.submit(kit.platformNow(K, "7")), ParamErrorCode.CONSTRAINT_CONFLICT);
        assertThat(effective(PlatformParams.DISCLOSURE_K)).isEqualTo(6);
        assertThat(effective(PlatformParams.DISCLOSURE_MIN_BACKFILL_BATCH)).isEqualTo(6);
    }

    @Test
    void 默认值下_最小回补批量已经在下限_不能再调小() {
        // 4 在取值范围以外；就算范围以后放开，也过不了“不能小于 k”
        kit.rejected(AUDITOR, () -> kit.service.submit(kit.platform(BATCH, "4", kit.now().plusDays(7), 7)),
                ParamErrorCode.VALUE_INVALID);
        assertThat(PlatformParams.DISCLOSURE_MIN_BACKFILL_BATCH.min()).isEqualTo("5");
        assertThat(effective(PlatformParams.DISCLOSURE_MIN_BACKFILL_BATCH)).isEqualTo(5);
    }
}
