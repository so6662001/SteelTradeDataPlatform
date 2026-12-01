package com.sdp.enterprise.qualification;

import static com.sdp.enterprise.EnterpriseTestKit.assertError;
import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.common.error.CommonErrorCode;
import com.sdp.enterprise.qualification.FirstReviewCommand.BrandLink;
import com.sdp.enterprise.qualification.FirstReviewCommand.CategoryConclusion;
import com.sdp.enterprise.qualification.FirstReviewCommand.MaterialCheck;
import com.sdp.enterprise.qualification.QualificationCategoryLookup.CategoryOption;
import com.sdp.enterprise.qualification.QualificationCategoryLookup.ProductOption;
import com.sdp.enterprise.qualification.QualificationChangeApplications.CheckedChange;
import com.sdp.enterprise.qualification.QualificationRules.CheckedSubmission;
import com.sdp.enterprise.qualification.QualificationSubmission.DeclaredBrand;
import com.sdp.enterprise.qualification.QualificationSubmission.DeclaredCategory;
import com.sdp.enterprise.qualification.QualificationSubmission.DeclaredMaterial;
import com.sdp.enterprise.qualification.QualificationView.SubmitKind;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

/**
 * 资格认证的规则（SM-01 各条转换的条件、UP-113、OP-25），都是纯计算，不连数据库。
 */
class QualificationRulesTest {

    private static final long ENT = 9_520_001L;
    private static final long OTHER_ENT = 9_520_002L;
    private static final String STEEL = "CONSTRUCTION_STEEL";
    private static final String PIPE = "PIPE";
    private static final String NS = "AUX_MATERIAL";
    private static final LocalDate TODAY = LocalDate.of(2026, 11, 30);

    /** 清单照初始内容：营业执照必传；生产能力三选一；品牌证明二选一；钢材各大类、非钢材各大类各一项必传。 */
    private static final List<MaterialItem> ITEMS = List.of(
            item(1, MaterialScope.ALL, "营业执照", MaterialRequirement.REQUIRED, null, true),
            item(2, MaterialScope.ALL, "排污许可证或排污登记回执", MaterialRequirement.ANY_OF_GROUP, "生产能力的证明", true),
            item(3, MaterialScope.ALL, "工业产品生产许可证", MaterialRequirement.ANY_OF_GROUP, "生产能力的证明", true),
            item(5, MaterialScope.ALL, "商标注册证或授权文件", MaterialRequirement.ANY_OF_GROUP, "自有品牌的证明", true),
            item(6, MaterialScope.ALL, "产品质量证明书或合格证样本", MaterialRequirement.ANY_OF_GROUP, "自有品牌的证明", true),
            item(7, MaterialScope.STEEL_EACH, "近一年的产品质量证明书样本", MaterialRequirement.REQUIRED, null, true),
            item(8, MaterialScope.NON_STEEL_EACH, "产品检验报告或型式检验报告", MaterialRequirement.REQUIRED, null, true),
            item(9, MaterialScope.ALL, "停用的一项", MaterialRequirement.REQUIRED, null, false));

    private static final Map<String, CategoryOption> CATALOG = catalog();

    // ---------------------------------------------------------------- 提交

    @Test
    void 提交_内容齐全_通过并归整() {
        CheckedSubmission checked = validate(full());
        assertThat(checked.categories()).extracting(ApplicationCategory::categoryCode).containsExactly(STEEL, NS);
        assertThat(checked.categories().get(0).steel()).isTrue();
        assertThat(checked.categories().get(1).steel()).isFalse();
        assertThat(checked.categories().get(0).declaredProductIds()).containsExactly(700101L, 700102L);
        assertThat(checked.hasSteel()).isTrue();
        assertThat(checked.hasNonSteel()).isTrue();
        assertThat(checked.brands().get(0).name()).isEqualTo("华固");
        assertThat(checked.brands().get(0).aliases()).containsExactly("HG", "华固牌");
        assertThat(checked.affiliates()).containsExactly("华固国际贸易有限公司");
        assertThat(checked.materials()).hasSize(5);
    }

    @Test
    void 提交_没有勾选承诺_3760() {
        Draft draft = full();
        draft.committed = false;
        assertError(() -> validate(draft), QualificationErrorCode.QUALIFICATION_COMMITMENT_REQUIRED);
    }

    @Test
    void 提交_至少一个资格品类_品类要存在在用不重复_3755() {
        Draft none = full();
        none.categories.clear();
        assertError(() -> validate(none), QualificationErrorCode.QUALIFICATION_CATEGORY_INVALID);

        Draft unknown = full();
        unknown.categories.add(new DeclaredCategory("NO_SUCH", List.of(1L)));
        assertError(() -> validate(unknown), QualificationErrorCode.QUALIFICATION_CATEGORY_INVALID);

        Draft disabled = full();
        disabled.categories.add(new DeclaredCategory("DISABLED_CAT", List.of(700990L)));
        assertError(() -> validate(disabled), QualificationErrorCode.QUALIFICATION_CATEGORY_INVALID);

        Draft twice = full();
        twice.categories.add(new DeclaredCategory(STEEL, List.of(700101L)));
        assertError(() -> validate(twice), QualificationErrorCode.QUALIFICATION_CATEGORY_INVALID);

        Draft tooMany = full();
        IntStream.range(0, QualificationRules.MAX_CATEGORIES)
                .forEach(i -> tooMany.categories.add(new DeclaredCategory("X" + i, List.of(1L))));
        assertError(() -> validate(tooMany), QualificationErrorCode.QUALIFICATION_CATEGORY_INVALID);
    }

    @Test
    void 提交_每个大类要选自产品名_品名属于这个大类在用不重复_3756() {
        Draft empty = full();
        empty.categories.set(0, new DeclaredCategory(STEEL, List.of()));
        assertError(() -> validate(empty), QualificationErrorCode.QUALIFICATION_PRODUCT_INVALID);

        Draft foreign = full();
        foreign.categories.set(0, new DeclaredCategory(STEEL, List.of(700501L)));
        assertError(() -> validate(foreign), QualificationErrorCode.QUALIFICATION_PRODUCT_INVALID);

        Draft disabled = full();
        disabled.categories.set(0, new DeclaredCategory(STEEL, List.of(700199L)));
        assertError(() -> validate(disabled), QualificationErrorCode.QUALIFICATION_PRODUCT_INVALID);

        Draft twice = full();
        twice.categories.set(0, new DeclaredCategory(STEEL, List.of(700101L, 700101L)));
        assertError(() -> validate(twice), QualificationErrorCode.QUALIFICATION_PRODUCT_INVALID);

        Draft nullId = full();
        nullId.categories.set(0, new DeclaredCategory(STEEL, Collections.singletonList(null)));
        assertError(() -> validate(nullId), QualificationErrorCode.QUALIFICATION_PRODUCT_INVALID);
    }

    @Test
    void 提交_至少一个品牌_名称证明齐全不重复_适用的大类在申报的品类里_3759() {
        Draft none = full();
        none.brands.clear();
        assertError(() -> validate(none), QualificationErrorCode.QUALIFICATION_BRAND_INVALID);

        Draft blank = full();
        blank.brands.set(0, new DeclaredBrand("  ", List.of(STEEL), BrandProofType.TRADEMARK_CERTIFICATE, null));
        assertError(() -> validate(blank), QualificationErrorCode.QUALIFICATION_BRAND_INVALID);

        Draft noProof = full();
        noProof.brands.set(0, new DeclaredBrand("华固", List.of(STEEL), null, null));
        assertError(() -> validate(noProof), QualificationErrorCode.QUALIFICATION_BRAND_INVALID);

        Draft outside = full();
        outside.brands.set(0, new DeclaredBrand("华固", List.of(PIPE), BrandProofType.TRADEMARK_CERTIFICATE, null));
        assertError(() -> validate(outside), QualificationErrorCode.QUALIFICATION_BRAND_INVALID);

        Draft noCategory = full();
        noCategory.brands.set(0, new DeclaredBrand("华固", List.of(), BrandProofType.TRADEMARK_CERTIFICATE, null));
        assertError(() -> validate(noCategory), QualificationErrorCode.QUALIFICATION_BRAND_INVALID);

        // 同名只看归一以后：空白和大小写不算区别
        Draft twice = full();
        twice.brands.add(new DeclaredBrand("华 固", List.of(NS), BrandProofType.QUALITY_CERTIFICATE, null));
        assertError(() -> validate(twice), QualificationErrorCode.QUALIFICATION_BRAND_INVALID);
        assertThat(ApplicationBrand.nameKey(" Hua Gu ")).isEqualTo("huagu");

        Draft longAlias = full();
        longAlias.brands.set(0, new DeclaredBrand("华固", List.of(STEEL), BrandProofType.TRADEMARK_CERTIFICATE,
                List.of("x".repeat(QualificationRules.MAX_BRAND_NAME_LENGTH + 1))));
        assertError(() -> validate(longAlias), QualificationErrorCode.QUALIFICATION_BRAND_INVALID);
    }

    @Test
    void 提交_材料和清单对不上_3758() {
        // 别的企业上传的文件
        Draft foreign = full();
        foreign.materials.set(0, new DeclaredMaterial(901, 1, null));
        assertError(() -> validate(foreign), QualificationErrorCode.QUALIFICATION_MATERIAL_INVALID);
        // 没有这份文件
        Draft missingFile = full();
        missingFile.materials.set(0, new DeclaredMaterial(999, 1, null));
        assertError(() -> validate(missingFile), QualificationErrorCode.QUALIFICATION_MATERIAL_INVALID);
        // 清单里没有这一项、这一项停用了
        Draft noItem = full();
        noItem.materials.set(0, new DeclaredMaterial(101, 77, null));
        assertError(() -> validate(noItem), QualificationErrorCode.QUALIFICATION_MATERIAL_INVALID);
        Draft disabledItem = full();
        disabledItem.materials.add(new DeclaredMaterial(106, 9, null));
        assertError(() -> validate(disabledItem), QualificationErrorCode.QUALIFICATION_MATERIAL_INVALID);
        // 分大类的项没有指明大类、指到没有申报的大类、钢材的项指到非钢材的大类
        Draft noCode = full();
        noCode.materials.set(3, new DeclaredMaterial(104, 7, null));
        assertError(() -> validate(noCode), QualificationErrorCode.QUALIFICATION_MATERIAL_INVALID);
        Draft undeclared = full();
        undeclared.materials.set(3, new DeclaredMaterial(104, 7, PIPE));
        assertError(() -> validate(undeclared), QualificationErrorCode.QUALIFICATION_MATERIAL_INVALID);
        Draft wrongKind = full();
        wrongKind.materials.set(3, new DeclaredMaterial(104, 7, NS));
        assertError(() -> validate(wrongKind), QualificationErrorCode.QUALIFICATION_MATERIAL_INVALID);
        // 不分大类的项指明了大类
        Draft extraCode = full();
        extraCode.materials.set(0, new DeclaredMaterial(101, 1, STEEL));
        assertError(() -> validate(extraCode), QualificationErrorCode.QUALIFICATION_MATERIAL_INVALID);
        // 同一份文件用了两次
        Draft twice = full();
        twice.materials.add(new DeclaredMaterial(101, 2, null));
        assertError(() -> validate(twice), QualificationErrorCode.QUALIFICATION_MATERIAL_INVALID);
    }

    @Test
    void 提交_材料不齐_必传的_同组任选其一的_每个大类的自产证明_3757() {
        Draft noLicense = full();
        noLicense.materials.remove(0);
        assertError(() -> validate(noLicense), QualificationErrorCode.QUALIFICATION_MATERIAL_MISSING);

        Draft noCapacity = full();
        noCapacity.materials.remove(1);
        assertError(() -> validate(noCapacity), QualificationErrorCode.QUALIFICATION_MATERIAL_MISSING);

        // 两个大类只交了钢材那一个的自产证明：不能凭一个大类的材料登记多个大类
        Draft oneCategoryOnly = full();
        oneCategoryOnly.materials.remove(4);
        assertError(() -> validate(oneCategoryOnly), QualificationErrorCode.QUALIFICATION_MATERIAL_MISSING);

        List<ApplicationCategory> declared = validate(full()).categories();
        assertThat(QualificationRules.missingMaterials(declared, List.of(), ITEMS, CATALOG)).containsExactly(
                "营业执照", "生产能力的证明（任选其一）", "自有品牌的证明（任选其一）", "建筑钢材：近一年的产品质量证明书样本",
                "配套辅材：产品检验报告或型式检验报告");
        // 同组的交了任何一份就算
        assertThat(QualificationRules.missingMaterials(declared, List.of(new DeclaredMaterial(1, 3, null)), ITEMS,
                CATALOG)).doesNotContain("生产能力的证明（任选其一）");
    }

    @Test
    void 提交_清单里没有分大类的项时_每个大类仍然要有指明给它的材料() {
        List<MaterialItem> onlyGeneral = ITEMS.stream().filter(item -> !item.perCategory()).toList();
        List<ApplicationCategory> declared = validate(full()).categories();
        assertThat(QualificationRules.missingMaterials(declared,
                List.of(new DeclaredMaterial(1, 1, null), new DeclaredMaterial(2, 2, null),
                        new DeclaredMaterial(3, 5, null)),
                onlyGeneral, CATALOG)).containsExactly("建筑钢材：自产的证明材料", "配套辅材：自产的证明材料");
    }

    @Test
    void 提交_关联企业太多太长_2003_空行和重复的去掉() {
        Draft tooMany = full();
        tooMany.affiliates = IntStream.rangeClosed(0, QualificationRules.MAX_AFFILIATES)
                .mapToObj(i -> "关联企业" + i).toList();
        assertError(() -> validate(tooMany), CommonErrorCode.INVALID_FIELD_FORMAT);
        assertError(() -> QualificationRules.names(List.of("x".repeat(QualificationRules.MAX_AFFILIATE_LENGTH + 1))),
                CommonErrorCode.INVALID_FIELD_FORMAT);
        assertThat(QualificationRules.names(List.of(" 甲 ", "", "甲", "乙"))).containsExactly("甲", "乙");
        assertThat(QualificationRules.names(null)).isEmpty();
    }

    // ---------------------------------------------------------------- 初审通过的条件

    @Test
    void 初审通过_条件都满足_没有拦的() {
        assertThat(blockers(passCommand())).isEmpty();
    }

    @Test
    void 初审通过_材料要逐项核对并且都相符() {
        PassDraft unchecked = passCommand();
        unchecked.materials.remove(0);
        assertThat(blockers(unchecked)).containsExactly("证明材料要逐项核对，并且都相符");
        PassDraft unmatched = passCommand();
        unmatched.materials.set(0, new MaterialCheck(101, MaterialVerdict.UNMATCHED));
        assertThat(blockers(unmatched)).containsExactly("证明材料要逐项核对，并且都相符");
    }

    @Test
    void 初审通过_四项审核内容都要给出结论并且满足() {
        for (ReviewCheck check : ReviewCheck.values()) {
            PassDraft missing = passCommand();
            missing.checks.remove(check);
            assertThat(blockers(missing)).as(check.name())
                    .containsExactly("审核内容“" + check.label() + "”要给出结论，并且满足");
            PassDraft no = passCommand();
            no.checks.put(check, false);
            assertThat(blockers(no)).as(check.name()).hasSize(1);
        }
    }

    @Test
    void 初审通过_逐个大类给结论_至少登记一个_登记的要有核实的自产品名() {
        PassDraft missing = passCommand();
        missing.categories.remove(1);
        assertThat(blockers(missing)).contains("资格品类“配套辅材”还没有给出登记或不登记的结论");

        // 申报多于能证明的，只登记能证明的部分：一个登记、一个不登记是可以的
        PassDraft partly = passCommand();
        partly.categories.set(1, new CategoryConclusion(NS, CategoryDecision.NOT_REGISTER, List.of()));
        partly.brands.set(1, new BrandLink(12, false));
        assertThat(blockers(partly)).isEmpty();

        PassDraft none = passCommand();
        none.categories.set(0, new CategoryConclusion(STEEL, CategoryDecision.NOT_REGISTER, List.of()));
        none.categories.set(1, new CategoryConclusion(NS, CategoryDecision.NOT_REGISTER, List.of()));
        assertThat(blockers(none)).contains("至少登记一个资格品类");

        PassDraft noProducts = passCommand();
        noProducts.categories.set(0, new CategoryConclusion(STEEL, CategoryDecision.REGISTER, List.of()));
        assertThat(blockers(noProducts))
                .containsExactly("登记的资格品类“建筑钢材”要有核实的自产品名，且品名属于这个品类并且在用");
        PassDraft foreignProduct = passCommand();
        foreignProduct.categories.set(0, new CategoryConclusion(STEEL, CategoryDecision.REGISTER, List.of(700501L)));
        assertThat(blockers(foreignProduct)).hasSize(1);
    }

    @Test
    void 初审通过_每个品牌要决定关联不关联_至少关联一个_关联的品牌适用的大类里要有登记的() {
        PassDraft undecided = passCommand();
        undecided.brands.remove(1);
        assertThat(blockers(undecided)).containsExactly("品牌“华固紧固”还没有决定关联不关联");

        PassDraft none = passCommand();
        none.brands.set(0, new BrandLink(11, false));
        none.brands.set(1, new BrandLink(12, false));
        assertThat(blockers(none)).containsExactly("至少关联一个品牌");

        PassDraft orphan = passCommand();
        orphan.categories.set(1, new CategoryConclusion(NS, CategoryDecision.NOT_REGISTER, List.of()));
        assertThat(blockers(orphan)).containsExactly("关联的品牌“华固紧固”适用的大类都不在登记的资格品类里");
    }

    @Test
    void 初审通过_有效期至须晚于今天() {
        PassDraft noDate = passCommand();
        noDate.validTo = null;
        assertThat(blockers(noDate)).containsExactly("有效期至须晚于今天");
        PassDraft today = passCommand();
        today.validTo = TODAY;
        assertThat(blockers(today)).containsExactly("有效期至须晚于今天");
    }

    // ---------------------------------------------------------------- 别的规则

    @Test
    void 依据必填_3761_太长_2003() {
        assertError(() -> QualificationRules.requireBasis(null), QualificationErrorCode.QUALIFICATION_BASIS_REQUIRED);
        assertError(() -> QualificationRules.requireBasis("   "), QualificationErrorCode.QUALIFICATION_BASIS_REQUIRED);
        assertError(() -> QualificationRules.requireBasis("x".repeat(QualificationRules.MAX_BASIS_LENGTH + 1)),
                CommonErrorCode.INVALID_FIELD_FORMAT);
        assertThat(QualificationRules.requireBasis(" 材料齐全 ")).isEqualTo("材料齐全");
    }

    @Test
    void 有效期至须晚于今天_3765() {
        assertError(() -> QualificationRules.requireValidTo(null, TODAY),
                QualificationErrorCode.QUALIFICATION_VALID_TO_INVALID);
        assertError(() -> QualificationRules.requireValidTo(TODAY, TODAY),
                QualificationErrorCode.QUALIFICATION_VALID_TO_INVALID);
        assertThat(QualificationRules.requireValidTo(TODAY.plusDays(1), TODAY)).isEqualTo(TODAY.plusDays(1));
    }

    @Test
    void 复核人不能是初审人_3763() {
        assertError(() -> QualificationRules.requireAnotherReviewer(501L, 501),
                QualificationErrorCode.QUALIFICATION_SECOND_REVIEWER_SAME);
        assertError(() -> QualificationRules.requireAnotherReviewer(null, 501),
                QualificationErrorCode.QUALIFICATION_SECOND_REVIEWER_SAME);
        QualificationRules.requireAnotherReviewer(501L, 502);
    }

    @Test
    void 到期提醒_到了哪一档发哪一档_每档只发一次_过了有效期不再提醒() {
        List<Integer> thresholds = List.of(60, 30, 7);
        assertThat(QualificationRules.dueReminder(61, thresholds, null)).isEmpty();
        assertThat(QualificationRules.dueReminder(60, thresholds, null)).contains(60);
        assertThat(QualificationRules.dueReminder(45, thresholds, 60)).isEmpty();
        assertThat(QualificationRules.dueReminder(30, thresholds, 60)).contains(30);
        assertThat(QualificationRules.dueReminder(7, thresholds, 30)).contains(7);
        assertThat(QualificationRules.dueReminder(0, thresholds, 7)).isEmpty();
        // 从来没有提醒过、已经很近了：只发最近的一档
        assertThat(QualificationRules.dueReminder(5, thresholds, null)).contains(7);
        assertThat(QualificationRules.dueReminder(-1, thresholds, null)).isEmpty();
        assertThat(QualificationRules.remainingDays(TODAY.plusDays(3), TODAY)).isEqualTo(3);
        assertThat(QualificationRules.remainingDays(TODAY, TODAY)).isZero();
        assertThat(QualificationRules.remainingDays(TODAY.minusDays(2), TODAY)).isEqualTo(-2);
        assertThat(QualificationRules.remainingDays(null, TODAY)).isNull();
    }

    @Test
    void 厂家现在按提交是在做什么() {
        assertThat(QualificationReader.submitKind(null, null, TODAY, 60)).isEqualTo(SubmitKind.FIRST);
        assertThat(kind(QualificationStatus.SUPPLEMENT, null, null)).isEqualTo(SubmitKind.SUPPLEMENT);
        assertThat(kind(QualificationStatus.REJECTED, null, null)).isEqualTo(SubmitKind.REAPPLY);
        assertThat(kind(QualificationStatus.REVOKED, null, null)).isEqualTo(SubmitKind.REAPPLY);
        assertThat(kind(QualificationStatus.PENDING_FIRST, null, null)).isNull();
        assertThat(kind(QualificationStatus.PENDING_SECOND, null, null)).isNull();
        assertThat(kind(QualificationStatus.SUSPENDED, TODAY.plusDays(10), null)).isNull();
        // 已通过：进了提醒期才能提交到期复核；已到期随时可以
        assertThat(kind(QualificationStatus.APPROVED, TODAY.plusDays(61), null)).isNull();
        assertThat(kind(QualificationStatus.APPROVED, TODAY.plusDays(60), null)).isEqualTo(SubmitKind.RENEWAL);
        assertThat(kind(QualificationStatus.EXPIRED, TODAY.minusDays(5), null)).isEqualTo(SubmitKind.RENEWAL);
        // 已经有一份到期复核在审：不能再提交，除非它被要求补充
        assertThat(kind(QualificationStatus.APPROVED, TODAY.plusDays(10), ApplicationStatus.PENDING_FIRST)).isNull();
        assertThat(kind(QualificationStatus.APPROVED, TODAY.plusDays(10), ApplicationStatus.PENDING_SECOND)).isNull();
        assertThat(kind(QualificationStatus.APPROVED, TODAY.plusDays(10), ApplicationStatus.SUPPLEMENT))
                .isEqualTo(SubmitKind.SUPPLEMENT);
        assertThat(kind(QualificationStatus.APPROVED, TODAY.plusDays(10), ApplicationStatus.REJECTED))
                .isEqualTo(SubmitKind.RENEWAL);
    }

    @Test
    void 材料清单项_分大类的项只适用于对应的那一种大类() {
        MaterialItem steel = ITEMS.get(5);
        MaterialItem nonSteel = ITEMS.get(6);
        assertThat(steel.perCategory()).isTrue();
        assertThat(steel.appliesTo(true)).isTrue();
        assertThat(steel.appliesTo(false)).isFalse();
        assertThat(nonSteel.appliesTo(false)).isTrue();
        assertThat(nonSteel.appliesTo(true)).isFalse();
        assertThat(ITEMS.get(0).perCategory()).isFalse();
    }

    // ---------------------------------------------------------------- 造数据

    private static SubmitKind kind(QualificationStatus status, LocalDate validTo, ApplicationStatus renewal) {
        LocalDateTime at = TODAY.atStartOfDay();
        MillQualification qualification = new MillQualification(1, ENT, "华固", status, 1, true, false,
                validTo == null ? null : validTo.minusYears(1), validTo, null, null, List.of(), 2, null, null, at, at);
        QualificationApplication current = renewal == null ? null
                : new QualificationApplication(2, "QA-1", 1, ENT, "华固", ApplicationType.RENEWAL, renewal, 1, true,
                        false, 1, 1, "张", at, at, List.of(), null, null, null, null, null, null, null, Map.of(),
                        List.of(), null, null);
        return QualificationReader.submitKind(qualification, current, TODAY, 60);
    }

    private static CheckedSubmission validate(Draft draft) {
        return QualificationRules.validate(new QualificationSubmission(draft.categories, draft.brands,
                draft.materials, draft.affiliates, draft.committed), CATALOG, ITEMS, files(), ENT);
    }

    /** 一份齐全的申报：一个钢材大类、一个非钢材大类，两个品牌，五份材料。 */
    private static Draft full() {
        Draft draft = new Draft();
        draft.categories.add(new DeclaredCategory(STEEL, List.of(700101L, 700102L)));
        draft.categories.add(new DeclaredCategory(NS, List.of(700901L)));
        draft.brands.add(new DeclaredBrand(" 华固 ", List.of(STEEL), BrandProofType.TRADEMARK_CERTIFICATE,
                List.of("HG", " 华固牌 ", "HG", "")));
        draft.brands.add(new DeclaredBrand("华固紧固", List.of(NS), BrandProofType.QUALITY_CERTIFICATE, null));
        draft.materials.add(new DeclaredMaterial(101, 1, null));
        draft.materials.add(new DeclaredMaterial(102, 2, null));
        draft.materials.add(new DeclaredMaterial(103, 5, null));
        draft.materials.add(new DeclaredMaterial(104, 7, STEEL));
        draft.materials.add(new DeclaredMaterial(105, 8, NS));
        return draft;
    }

    private static List<String> blockers(PassDraft draft) {
        return QualificationRules.firstPassBlockers(submitted(), new FirstReviewCommand(ReviewResult.PASS, "材料齐全",
                draft.checks, draft.materials, draft.categories, draft.brands, List.of(), draft.validTo), CATALOG,
                TODAY);
    }

    /** 被审的申请：照 full() 交上来的样子，品牌行标识是 11、12。 */
    private static ApplicationView submitted() {
        CheckedSubmission checked = validate(full());
        LocalDateTime at = TODAY.atStartOfDay();
        QualificationApplication application = new QualificationApplication(2, "QA-1", 1, ENT, "华固钢铁",
                ApplicationType.FIRST, ApplicationStatus.PENDING_FIRST, 1, true, true, 1, 1, "张", at, at, List.of(),
                null, null, null, null, null, null, null, Map.of(), List.of(), null, null);
        List<ApplicationBrand> brands = List.of(
                new ApplicationBrand(11, ENT, "华固", List.of(STEEL), BrandProofType.TRADEMARK_CERTIFICATE, List.of(),
                        null, false),
                new ApplicationBrand(12, ENT, "华固紧固", List.of(NS), BrandProofType.QUALITY_CERTIFICATE, List.of(),
                        null, false));
        List<ApplicationMaterial> materials = checked.materials().stream()
                .map(material -> new ApplicationMaterial(files().get(material.materialId()), material.itemId(),
                        material.categoryCode(), null))
                .toList();
        return new ApplicationView(application, checked.categories(), brands, materials);
    }

    private static PassDraft passCommand() {
        PassDraft draft = new PassDraft();
        for (ReviewCheck check : ReviewCheck.values()) {
            draft.checks.put(check, true);
        }
        for (long id = 101; id <= 105; id++) {
            draft.materials.add(new MaterialCheck(id, MaterialVerdict.MATCHED));
        }
        draft.categories.add(new CategoryConclusion(STEEL, CategoryDecision.REGISTER, List.of(700101L)));
        draft.categories.add(new CategoryConclusion(NS, CategoryDecision.REGISTER, List.of(700901L)));
        draft.brands.add(new BrandLink(11, true));
        draft.brands.add(new BrandLink(12, true));
        draft.validTo = TODAY.plusYears(1);
        return draft;
    }

    // ---------------------------------------------------------------- 资格变更：增加资格大类（T-M1-09）

    @Test
    void 资格变更_只交各大类的自产证明_通过并归整() {
        CheckedChange checked = QualificationRules.validateChange(
                List.of(new DeclaredCategory(PIPE, List.of(700501L)), new DeclaredCategory(NS, List.of(700901L))),
                List.of(new DeclaredMaterial(101L, 7L, PIPE), new DeclaredMaterial(102L, 8L, NS)), CATALOG, ITEMS,
                files(), ENT);

        assertThat(checked.categories()).extracting(ApplicationCategory::categoryCode).containsExactly(PIPE, NS);
        assertThat(checked.categories().get(0).declaredProductIds()).containsExactly(700501L);
        assertThat(checked.materials()).containsExactly(new DeclaredMaterial(101L, 7L, PIPE),
                new DeclaredMaterial(102L, 8L, NS));
        assertThat(checked.hasSteel()).isTrue();
        assertThat(checked.hasNonSteel()).isTrue();
    }

    @Test
    void 资格变更_大类和品名的要求同首次申请_3755_3756() {
        List<DeclaredMaterial> proof = List.of(new DeclaredMaterial(101L, 7L, PIPE));
        assertError(() -> QualificationRules.validateChange(List.of(), List.of(), CATALOG, ITEMS, files(), ENT),
                QualificationErrorCode.QUALIFICATION_CATEGORY_INVALID);
        assertError(() -> QualificationRules.validateChange(List.of(new DeclaredCategory("NO_SUCH", List.of(1L))),
                List.of(), CATALOG, ITEMS, files(), ENT), QualificationErrorCode.QUALIFICATION_CATEGORY_INVALID);
        assertError(() -> QualificationRules.validateChange(
                List.of(new DeclaredCategory("DISABLED_CAT", List.of(700990L))), List.of(), CATALOG, ITEMS, files(),
                ENT), QualificationErrorCode.QUALIFICATION_CATEGORY_INVALID);
        assertError(() -> QualificationRules.validateChange(
                List.of(new DeclaredCategory(PIPE, List.of(700501L)), new DeclaredCategory(PIPE, List.of(700501L))),
                proof, CATALOG, ITEMS, files(), ENT), QualificationErrorCode.QUALIFICATION_CATEGORY_INVALID);
        assertError(() -> QualificationRules.validateChange(List.of(new DeclaredCategory(PIPE, List.of())), proof,
                CATALOG, ITEMS, files(), ENT), QualificationErrorCode.QUALIFICATION_PRODUCT_INVALID);
        assertError(() -> QualificationRules.validateChange(List.of(new DeclaredCategory(PIPE, List.of(700101L))),
                proof, CATALOG, ITEMS, files(), ENT), QualificationErrorCode.QUALIFICATION_PRODUCT_INVALID);
    }

    @Test
    void 资格变更_每个要增加的大类都要有自产证明_3757() {
        assertError(() -> QualificationRules.validateChange(List.of(new DeclaredCategory(PIPE, List.of(700501L))),
                List.of(), CATALOG, ITEMS, files(), ENT), QualificationErrorCode.QUALIFICATION_MATERIAL_MISSING);
        assertError(() -> QualificationRules.validateChange(
                List.of(new DeclaredCategory(PIPE, List.of(700501L)), new DeclaredCategory(NS, List.of(700901L))),
                List.of(new DeclaredMaterial(101L, 7L, PIPE)), CATALOG, ITEMS, files(), ENT),
                QualificationErrorCode.QUALIFICATION_MATERIAL_MISSING);
    }

    @Test
    void 资格变更_不收不分大类的材料_别家的材料_和大类对不上的材料_3758() {
        List<DeclaredCategory> pipe = List.of(new DeclaredCategory(PIPE, List.of(700501L)));
        // 营业执照这一类不分大类的材料首次申请时已经交过，增加大类只收各大类的自产证明
        assertError(() -> QualificationRules.validateChange(pipe,
                List.of(new DeclaredMaterial(101L, 7L, PIPE), new DeclaredMaterial(102L, 1L, null)), CATALOG, ITEMS,
                files(), ENT), QualificationErrorCode.QUALIFICATION_MATERIAL_INVALID);
        assertError(() -> QualificationRules.validateChange(pipe, List.of(new DeclaredMaterial(901L, 7L, PIPE)),
                CATALOG, ITEMS, files(), ENT), QualificationErrorCode.QUALIFICATION_MATERIAL_INVALID);
        // 钢材的大类交了非钢材那一项、指给了没有申报的大类、同一份材料用了两次
        assertError(() -> QualificationRules.validateChange(pipe, List.of(new DeclaredMaterial(101L, 8L, PIPE)),
                CATALOG, ITEMS, files(), ENT), QualificationErrorCode.QUALIFICATION_MATERIAL_INVALID);
        assertError(() -> QualificationRules.validateChange(pipe, List.of(new DeclaredMaterial(101L, 7L, STEEL)),
                CATALOG, ITEMS, files(), ENT), QualificationErrorCode.QUALIFICATION_MATERIAL_INVALID);
        assertError(() -> QualificationRules.validateChange(pipe,
                List.of(new DeclaredMaterial(101L, 7L, PIPE), new DeclaredMaterial(101L, 7L, PIPE)), CATALOG, ITEMS,
                files(), ENT), QualificationErrorCode.QUALIFICATION_MATERIAL_INVALID);
    }

    private static Map<Long, QualificationMaterial> files() {
        Map<Long, QualificationMaterial> files = new HashMap<>();
        for (long id = 101; id <= 106; id++) {
            files.put(id, file(id, ENT));
        }
        files.put(901L, file(901, OTHER_ENT));
        for (long id = 1; id <= 3; id++) {
            files.put(id, file(id, ENT));
        }
        return files;
    }

    private static QualificationMaterial file(long id, long enterpriseId) {
        return new QualificationMaterial(id, enterpriseId, "文件" + id + ".pdf", "application/pdf", 10,
                "0".repeat(64), "qualification/" + enterpriseId + "/" + id, 1, "张", TODAY.atStartOfDay());
    }

    private static MaterialItem item(long id, MaterialScope scope, String name, MaterialRequirement requirement,
            String group, boolean enabled) {
        return new MaterialItem(id, scope, name, "核对要点", requirement, group, enabled, (int) id * 10, 1);
    }

    private static Map<String, CategoryOption> catalog() {
        Map<String, CategoryOption> catalog = new HashMap<>();
        catalog.put(STEEL, new CategoryOption(STEEL, "建筑钢材", true, true, true, List.of(
                new ProductOption(700101, "螺纹钢", true), new ProductOption(700102, "盘螺", true),
                new ProductOption(700199, "停用的品名", false))));
        catalog.put(PIPE, new CategoryOption(PIPE, "管材", true, true, true,
                List.of(new ProductOption(700501, "焊管", true))));
        catalog.put(NS, new CategoryOption(NS, "配套辅材", true, true, false,
                List.of(new ProductOption(700901, "钢筋连接套筒", true))));
        catalog.put("DISABLED_CAT", new CategoryOption("DISABLED_CAT", "停用的大类", false, true, true,
                List.of(new ProductOption(700990, "某品名", true))));
        return catalog;
    }

    private static final class Draft {
        final List<DeclaredCategory> categories = new ArrayList<>();
        final List<DeclaredBrand> brands = new ArrayList<>();
        final List<DeclaredMaterial> materials = new ArrayList<>();
        List<String> affiliates = List.of(" 华固国际贸易有限公司 ", "");
        boolean committed = true;
    }

    private static final class PassDraft {
        final Map<ReviewCheck, Boolean> checks = new EnumMap<>(ReviewCheck.class);
        final List<MaterialCheck> materials = new ArrayList<>();
        final List<CategoryConclusion> categories = new ArrayList<>();
        final List<BrandLink> brands = new ArrayList<>();
        LocalDate validTo;
    }
}
