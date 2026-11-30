package com.sdp.enterprise.admission;

import static com.sdp.enterprise.EnterpriseTestKit.assertError;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

import com.sdp.common.error.CommonErrorCode;
import com.sdp.ports.PortErrorCode;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * 申报内容的规则和审核结论的规则。大类清单用原型那一份：钢材八个、非钢材受理的一个（配套辅材）、不受理的五个。
 */
class AdmissionRulesTest {

    private static final AcceptedCategoryLookup LOOKUP = InMemoryAcceptedCategoryLookup.prototypeCatalog();
    private static final String STEEL = "CONSTRUCTION_STEEL";
    private static final String STEEL_2 = "MEDIUM_PLATE";
    private static final String NS_ACCEPTED = "AUX_MATERIAL";
    private static final String NS_REFUSED = "NS_CEMENT";
    private static final String NS_REFUSED_2 = "NS_CABLE";

    // ------------------------------------------------------------ 申报的内容

    @Test
    void 申报合规_主营的排在最前_其余按申报的顺序() {
        List<EvaluatedCategory> declared = validate(submission(BusinessForm.TRADER,
                category(NS_ACCEPTED, false), category(STEEL, true), category(NS_REFUSED, false)));

        assertThat(declared.stream().map(EvaluatedCategory::categoryCode).toList())
                .containsExactly(STEEL, NS_ACCEPTED, NS_REFUSED);
        assertThat(declared.get(0).main()).isTrue();
        assertThat(declared.get(0).acceptance().steel()).isTrue();
        assertThat(declared.get(2).acceptance().accepted()).isFalse();
    }

    @Test
    void 经营大类至少一个_最多五十个_不能重复() {
        assertError(() -> AdmissionRules.categoryCodes(submission(BusinessForm.TRADER)),
                CommonErrorCode.INVALID_FIELD_FORMAT);
        assertError(() -> AdmissionRules.categoryCodes(new AdmissionSubmission(null, BusinessForm.TRADER, null,
                null, null)), CommonErrorCode.INVALID_FIELD_FORMAT);
        assertError(() -> AdmissionRules.categoryCodes(submission(BusinessForm.TRADER, category(STEEL, true),
                category(STEEL, false))), CommonErrorCode.INVALID_FIELD_FORMAT);

        List<DeclaredCategory> many = new ArrayList<>();
        for (int i = 0; i <= AdmissionRules.MAX_CATEGORIES; i++) {
            many.add(category("C" + i, i == 0));
        }
        assertError(() -> AdmissionRules.categoryCodes(new AdmissionSubmission(many, BusinessForm.TRADER, null, null,
                null)), CommonErrorCode.INVALID_FIELD_FORMAT);
        assertThat(AdmissionRules.categoryCodes(new AdmissionSubmission(many.subList(0, 50), BusinessForm.TRADER,
                null, null, null))).hasSize(50);
    }

    @Test
    void 大类编码只能是大写字母数字下划线_最长三十二位_不合的不拿去问品类() {
        for (String bad : Arrays.asList(null, "", "steel", "STEEL-PIPE", "钢材", "A B", "X".repeat(33),
                "A'; DROP TABLE x; --")) {
            assertError(() -> AdmissionRules.categoryCodes(submission(BusinessForm.TRADER, category(bad, true))),
                    CommonErrorCode.INVALID_FIELD_FORMAT);
        }
        assertError(() -> AdmissionRules.categoryCodes(new AdmissionSubmission(Arrays.asList((DeclaredCategory) null),
                BusinessForm.TRADER, null, null, null)), CommonErrorCode.INVALID_FIELD_FORMAT);
        assertThat(AdmissionRules.categoryCodes(submission(BusinessForm.TRADER, category("X".repeat(32), true))))
                .containsExactly("X".repeat(32));
    }

    @Test
    void 品类里没有或者已经停用的大类不能申报() {
        assertError(() -> validate(submission(BusinessForm.TRADER, category(STEEL, true),
                category("NO_SUCH_CATEGORY", false))), AdmissionErrorCode.ADMISSION_CATEGORY_INVALID);

        AcceptedCategoryLookup withDisabled = new InMemoryAcceptedCategoryLookup(List.of(
                new CategoryAcceptance("OLD", "停用的大类", true, false, false, true),
                new CategoryAcceptance(STEEL, "建筑钢材", true, true, true, true)));
        AdmissionSubmission submission = submission(BusinessForm.TRADER, category(STEEL, true),
                category("OLD", false));
        assertError(() -> AdmissionRules.validate(submission,
                withDisabled.lookup(AdmissionRules.categoryCodes(submission))),
                AdmissionErrorCode.ADMISSION_CATEGORY_INVALID);
    }

    @Test
    void 不在受理范围内的大类可以申报_受理范围只影响审核结论() {
        assertThatCode(() -> validate(submission(BusinessForm.TRADER, category(NS_REFUSED, true))))
                .doesNotThrowAnyException();
    }

    @Test
    void 主营大类正好一个_没标或者标了两个都不行() {
        assertError(() -> validate(submission(BusinessForm.TRADER, category(STEEL, false),
                category(STEEL_2, false))), AdmissionErrorCode.ADMISSION_MAIN_CATEGORY_INVALID);
        assertError(() -> validate(submission(BusinessForm.TRADER, category(STEEL, true), category(STEEL_2, true))),
                AdmissionErrorCode.ADMISSION_MAIN_CATEGORY_INVALID);
    }

    @Test
    void 企业类型必填() {
        assertError(() -> validate(submission(null, category(STEEL, true))), CommonErrorCode.REQUIRED_FIELD_MISSING);
    }

    @Test
    void 所在地只收行政区划代码的样子() {
        assertThatCode(() -> validate(new AdmissionSubmission(List.of(category(STEEL, true)), BusinessForm.TRADER,
                "310000", null, null))).doesNotThrowAnyException();
        for (String bad : List.of("上海", "31000a", "1", "1234567890123")) {
            assertError(() -> validate(new AdmissionSubmission(List.of(category(STEEL, true)), BusinessForm.TRADER,
                    bad, null, null)), CommonErrorCode.INVALID_FIELD_FORMAT);
        }
    }

    @Test
    void 规模档分两项_钢材档只在申报了钢材时能填_非钢材档只在申报了非钢材时能填() {
        assertThatCode(() -> validate(new AdmissionSubmission(List.of(category(STEEL, true),
                category(NS_ACCEPTED, false)), BusinessForm.TRADER, null, "TIER_2", "NS_TIER_1")))
                .doesNotThrowAnyException();
        assertThatCode(() -> validate(new AdmissionSubmission(List.of(category(STEEL, true)), BusinessForm.TRADER,
                null, "TIER_2", null))).doesNotThrowAnyException();

        assertError(() -> validate(new AdmissionSubmission(List.of(category(STEEL, true)), BusinessForm.TRADER, null,
                null, "NS_TIER_1")), AdmissionErrorCode.ADMISSION_SCALE_TIER_MISMATCH);
        assertError(() -> validate(new AdmissionSubmission(List.of(category(NS_ACCEPTED, true)), BusinessForm.TRADER,
                null, "TIER_2", null)), AdmissionErrorCode.ADMISSION_SCALE_TIER_MISMATCH);
        assertError(() -> validate(new AdmissionSubmission(List.of(category(STEEL, true)), BusinessForm.TRADER, null,
                "一千吨以上", null)), CommonErrorCode.INVALID_FIELD_FORMAT);
    }

    @Test
    void 只经营非钢材_就是申报的大类里没有钢材() {
        assertThat(AdmissionRules.nonSteelOnly(evaluated(NS_ACCEPTED))).isTrue();
        assertThat(AdmissionRules.nonSteelOnly(evaluated(NS_ACCEPTED, NS_REFUSED))).isTrue();
        assertThat(AdmissionRules.nonSteelOnly(evaluated(NS_ACCEPTED, STEEL))).isFalse();
        assertThat(AdmissionRules.nonSteelOnly(evaluated(STEEL))).isFalse();
    }

    @Test
    void 受理范围_至少一个在受理范围内才算() {
        assertThat(AdmissionRules.anyAccepted(evaluated(NS_REFUSED, NS_REFUSED_2))).isFalse();
        assertThat(AdmissionRules.anyAccepted(evaluated(NS_REFUSED, NS_ACCEPTED))).isTrue();
        assertThat(AdmissionRules.anyAccepted(evaluated(STEEL))).isTrue();
    }

    // ------------------------------------------------------------ 能不能通过

    @Test
    void 通过的四个条件_缺哪个就有哪个阻碍() {
        assertThat(blockers(BusinessForm.TRADER, true, true, STEEL)).isEmpty();
        assertThat(blockers(BusinessForm.TRADER, true, true, NS_ACCEPTED)).as("只经营非钢材的经销商也能通过").isEmpty();
        assertThat(blockers(BusinessForm.TRADER, true, true, NS_REFUSED, NS_ACCEPTED))
                .as("有一个在受理范围内就够").isEmpty();
        assertThat(blockers(BusinessForm.TRADER, true, true, NS_REFUSED, NS_REFUSED_2))
                .containsExactly(ApproveBlocker.NO_ACCEPTED_CATEGORY);
        assertThat(blockers(BusinessForm.PROCESSOR, true, true, STEEL))
                .containsExactly(ApproveBlocker.FORM_NOT_ADMITTED);
        assertThat(blockers(BusinessForm.END_USER, true, true, STEEL))
                .containsExactly(ApproveBlocker.FORM_NOT_ADMITTED);
        assertThat(blockers(BusinessForm.TRADER, false, true, STEEL)).containsExactly(ApproveBlocker.NOT_CERTIFIED);
        assertThat(blockers(BusinessForm.TRADER, true, false, STEEL))
                .containsExactly(ApproveBlocker.AGREEMENT_NOT_CONFIRMED);
        assertThat(blockers(BusinessForm.END_USER, false, false, NS_REFUSED))
                .containsExactlyInAnyOrder(ApproveBlocker.values());
    }

    @Test
    void 业务方纳入了加工企业以后_加工企业不再被企业类型拦住() {
        AdmissionPolicy widened = new AdmissionPolicy(Set.of(BusinessForm.TRADER, BusinessForm.PROCESSOR));
        assertThat(AdmissionRules.blockers(BusinessForm.PROCESSOR, evaluated(STEEL), true, true, widened)).isEmpty();
        assertThat(AdmissionRules.blockers(BusinessForm.END_USER, evaluated(STEEL), true, true, widened))
                .containsExactly(ApproveBlocker.FORM_NOT_ADMITTED);
        assertThat(AdmissionPolicy.DEFAULT.admittedForms()).containsExactly(BusinessForm.TRADER);
    }

    // ------------------------------------------------------------ 现在能下哪些结论

    @Test
    void 能下的结论_全部不在受理范围内的只能登记意向_企业类型没纳入的只能暂缓_条件齐了才能通过() {
        assertThat(AdmissionRules.allowedConclusions(AdmissionStatus.PENDING, EnumSet.noneOf(ApproveBlocker.class)))
                .containsExactly(AdmissionConclusion.APPROVE, AdmissionConclusion.RETURN);
        assertThat(AdmissionRules.allowedConclusions(AdmissionStatus.PENDING,
                EnumSet.of(ApproveBlocker.NO_ACCEPTED_CATEGORY)))
                .containsExactly(AdmissionConclusion.REGISTER_INTENT, AdmissionConclusion.RETURN);
        assertThat(AdmissionRules.allowedConclusions(AdmissionStatus.PENDING,
                EnumSet.of(ApproveBlocker.NO_ACCEPTED_CATEGORY, ApproveBlocker.FORM_NOT_ADMITTED)))
                .as("两样都占的按登记意向").containsExactly(AdmissionConclusion.REGISTER_INTENT, AdmissionConclusion.RETURN);
        assertThat(AdmissionRules.allowedConclusions(AdmissionStatus.PENDING,
                EnumSet.of(ApproveBlocker.FORM_NOT_ADMITTED, ApproveBlocker.NOT_CERTIFIED)))
                .containsExactly(AdmissionConclusion.DEFER, AdmissionConclusion.RETURN);
        assertThat(AdmissionRules.allowedConclusions(AdmissionStatus.PENDING,
                EnumSet.of(ApproveBlocker.NOT_CERTIFIED))).containsExactly(AdmissionConclusion.RETURN);
        assertThat(AdmissionRules.allowedConclusions(AdmissionStatus.PENDING,
                EnumSet.of(ApproveBlocker.AGREEMENT_NOT_CONFIRMED))).containsExactly(AdmissionConclusion.RETURN);
    }

    @Test
    void 不在待审核的申请一个结论都不能下() {
        for (AdmissionStatus status : AdmissionStatus.values()) {
            if (status != AdmissionStatus.PENDING) {
                assertThat(AdmissionRules.allowedConclusions(status, EnumSet.noneOf(ApproveBlocker.class)))
                        .as(status.name()).isEmpty();
            }
        }
    }

    @Test
    void 能下的结论和下结论时的检查是同一套_每种阻碍的组合都对得上() {
        ApproveBlocker[] all = ApproveBlocker.values();
        for (int mask = 0; mask < 1 << all.length; mask++) {
            Set<ApproveBlocker> blockers = EnumSet.noneOf(ApproveBlocker.class);
            for (int i = 0; i < all.length; i++) {
                if ((mask & 1 << i) != 0) {
                    blockers.add(all[i]);
                }
            }
            List<AdmissionConclusion> allowed = AdmissionRules.allowedConclusions(AdmissionStatus.PENDING, blockers);
            for (AdmissionConclusion conclusion : AdmissionConclusion.values()) {
                boolean passes;
                try {
                    AdmissionRules.requireAllowed(conclusion, blockers, List.of(SupplementItem.OTHER));
                    passes = true;
                } catch (com.sdp.common.error.BizException e) {
                    passes = false;
                }
                assertThat(passes).as(blockers + " " + conclusion).isEqualTo(allowed.contains(conclusion));
            }
        }
    }

    @Test
    void 不能下的结论各有错误码() {
        Set<SupplementItem> none = Set.of();
        // 通过：缺哪个条件报哪个，几个都缺的先报大类、再报企业类型、再报认证、最后报协议
        assertError(() -> AdmissionRules.requireAllowed(AdmissionConclusion.APPROVE,
                EnumSet.allOf(ApproveBlocker.class), none), AdmissionErrorCode.ADMISSION_NO_ACCEPTED_CATEGORY);
        assertError(() -> AdmissionRules.requireAllowed(AdmissionConclusion.APPROVE,
                EnumSet.of(ApproveBlocker.FORM_NOT_ADMITTED, ApproveBlocker.NOT_CERTIFIED,
                        ApproveBlocker.AGREEMENT_NOT_CONFIRMED), none), AdmissionErrorCode.ADMISSION_FORM_NOT_ADMITTED);
        assertError(() -> AdmissionRules.requireAllowed(AdmissionConclusion.APPROVE,
                EnumSet.of(ApproveBlocker.NOT_CERTIFIED, ApproveBlocker.AGREEMENT_NOT_CONFIRMED), none),
                PortErrorCode.ENTERPRISE_NOT_CERTIFIED);
        assertError(() -> AdmissionRules.requireAllowed(AdmissionConclusion.APPROVE,
                EnumSet.of(ApproveBlocker.AGREEMENT_NOT_CONFIRMED), none),
                AdmissionErrorCode.ADMISSION_AGREEMENT_NOT_CONFIRMED);
        // 登记意向：只用于大类全部不在受理范围内的
        assertError(() -> AdmissionRules.requireAllowed(AdmissionConclusion.REGISTER_INTENT,
                EnumSet.noneOf(ApproveBlocker.class), none), AdmissionErrorCode.ADMISSION_INTENT_NOT_APPLICABLE);
        assertError(() -> AdmissionRules.requireAllowed(AdmissionConclusion.REGISTER_INTENT,
                EnumSet.of(ApproveBlocker.FORM_NOT_ADMITTED), none),
                AdmissionErrorCode.ADMISSION_INTENT_NOT_APPLICABLE);
        // 暂缓：只用于企业类型没纳入、而且不是大类全部不受理的
        assertError(() -> AdmissionRules.requireAllowed(AdmissionConclusion.DEFER,
                EnumSet.noneOf(ApproveBlocker.class), none), AdmissionErrorCode.ADMISSION_DEFER_NOT_APPLICABLE);
        assertError(() -> AdmissionRules.requireAllowed(AdmissionConclusion.DEFER,
                EnumSet.of(ApproveBlocker.NO_ACCEPTED_CATEGORY, ApproveBlocker.FORM_NOT_ADMITTED), none),
                AdmissionErrorCode.ADMISSION_DEFER_NOT_APPLICABLE);
        // 退回补充：要列出补充什么
        assertError(() -> AdmissionRules.requireAllowed(AdmissionConclusion.RETURN,
                EnumSet.noneOf(ApproveBlocker.class), none), AdmissionErrorCode.ADMISSION_SUPPLEMENT_REQUIRED);
        assertError(() -> AdmissionRules.requireAllowed(AdmissionConclusion.RETURN,
                EnumSet.noneOf(ApproveBlocker.class), null), AdmissionErrorCode.ADMISSION_SUPPLEMENT_REQUIRED);
    }

    @Test
    void 每种阻碍通过时报什么_企业认证用端口的错误码() {
        assertThat(ApproveBlocker.NO_ACCEPTED_CATEGORY.errorCode())
                .isEqualTo(AdmissionErrorCode.ADMISSION_NO_ACCEPTED_CATEGORY);
        assertThat(ApproveBlocker.FORM_NOT_ADMITTED.errorCode())
                .isEqualTo(AdmissionErrorCode.ADMISSION_FORM_NOT_ADMITTED);
        assertThat(ApproveBlocker.NOT_CERTIFIED.errorCode()).isNull();
        assertThat(ApproveBlocker.AGREEMENT_NOT_CONFIRMED.errorCode())
                .isEqualTo(AdmissionErrorCode.ADMISSION_AGREEMENT_NOT_CONFIRMED);
    }

    // ------------------------------------------------------------ 辅助

    private static DeclaredCategory category(String code, boolean main) {
        return new DeclaredCategory(code, main);
    }

    private static AdmissionSubmission submission(BusinessForm form, DeclaredCategory... categories) {
        return new AdmissionSubmission(List.of(categories), form, null, null, null);
    }

    private static List<EvaluatedCategory> validate(AdmissionSubmission submission) {
        return AdmissionRules.validate(submission, LOOKUP.lookup(AdmissionRules.categoryCodes(submission)));
    }

    /** 申报了这几个大类（第一个是主营）。 */
    private static List<EvaluatedCategory> evaluated(String... codes) {
        List<DeclaredCategory> declared = new ArrayList<>();
        for (String code : codes) {
            declared.add(category(code, declared.isEmpty()));
        }
        return validate(new AdmissionSubmission(declared, BusinessForm.TRADER, null, null, null));
    }

    private static Set<ApproveBlocker> blockers(BusinessForm form, boolean certified, boolean agreementConfirmed,
            String... codes) {
        return AdmissionRules.blockers(form, evaluated(codes), certified, agreementConfirmed, AdmissionPolicy.DEFAULT);
    }
}
