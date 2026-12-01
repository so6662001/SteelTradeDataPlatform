package com.sdp.enterprise.qualification;

import com.sdp.common.error.BizException;
import com.sdp.common.error.CommonErrorCode;
import com.sdp.enterprise.EnterpriseText;
import com.sdp.enterprise.qualification.FirstReviewCommand.BrandLink;
import com.sdp.enterprise.qualification.FirstReviewCommand.CategoryConclusion;
import com.sdp.enterprise.qualification.FirstReviewCommand.MaterialCheck;
import com.sdp.enterprise.qualification.QualificationCategoryLookup.CategoryOption;
import com.sdp.enterprise.qualification.QualificationCategoryLookup.ProductOption;
import com.sdp.enterprise.qualification.QualificationSubmission.DeclaredBrand;
import com.sdp.enterprise.qualification.QualificationSubmission.DeclaredCategory;
import com.sdp.enterprise.qualification.QualificationSubmission.DeclaredMaterial;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * 资格认证里“能不能”的规则，都是纯计算：给什么算什么，不读写任何东西。
 *
 * <ul>
 *   <li>提交（SM-01“未申请 → 待初审”的条件，UP-113）：至少一个资格品类；每个大类有自产品名、有证明材料；
 *       材料按材料清单的要求交齐；至少一个自有品牌；勾选承诺。</li>
 *   <li>初审通过（SM-01“待初审 → 待复核”的条件，OP-25，原型审核弹窗里通过前的核对）：材料逐项相符；四项审核内容都满足；
 *       逐个大类给出结论，至少登记一个，登记的大类有核实的自产品名；至少关联一个品牌，且它适用的大类里有登记的；
 *       有效期至晚于今天。</li>
 *   <li>复核（SM-01“待复核 → 已通过”的条件）：复核人不是初审人。</li>
 *   <li>资格变更（已有资格的厂家申请增加资格大类，UP-117）：每个要增加的大类有自产品名、按清单交齐自产证明；
 *       初审通过不查品牌和有效期至。</li>
 *   <li>初审和复核的每个结论、暂停、撤销：写明依据。恢复可以不写（SM-01 和原型都没有要求）。</li>
 * </ul>
 */
public final class QualificationRules {

    public static final int MAX_CATEGORIES = 30;
    public static final int MAX_PRODUCTS_PER_CATEGORY = 60;
    public static final int MAX_BRANDS = 30;
    public static final int MAX_BRAND_NAME_LENGTH = 100;
    public static final int MAX_ALIASES = 20;
    public static final int MAX_MATERIALS = 100;
    public static final int MAX_AFFILIATES = 20;
    public static final int MAX_AFFILIATE_LENGTH = 80;
    public static final int MAX_FILE_NAME_LENGTH = 200;
    public static final int MAX_BASIS_LENGTH = EnterpriseText.MAX_LENGTH;

    private QualificationRules() {
    }

    /**
     * 核对厂家提交的申报内容，返回归整好的结果。
     *
     * @param catalog      申报的大类在品类树里现在的情况（没有的编码不在里面）
     * @param items        材料清单的全部项
     * @param files        申报里提到的材料的元信息（没有的不在里面）
     * @param enterpriseId 提交的企业
     * @throws BizException 3760 没有勾选承诺；3755 资格品类不对；3756 自产品名不对；3759 品牌不对；
     *                      3758 材料和清单对不上；3757 材料不齐；2003 关联企业的名称太长、太多
     */
    public static CheckedSubmission validate(QualificationSubmission submission, Map<String, CategoryOption> catalog,
            Collection<MaterialItem> items, Map<Long, QualificationMaterial> files, long enterpriseId) {
        if (!submission.committed()) {
            throw new BizException(QualificationErrorCode.QUALIFICATION_COMMITMENT_REQUIRED);
        }
        List<ApplicationCategory> categories = checkCategories(submission.categories(), catalog);
        Map<String, ApplicationCategory> declared = new LinkedHashMap<>();
        categories.forEach(category -> declared.put(category.categoryCode(), category));
        List<DeclaredBrand> brands = checkBrands(submission.brands(), declared.keySet());
        List<DeclaredMaterial> materials = checkMaterials(submission.materials(), declared, items, files,
                enterpriseId);
        List<String> missing = missingMaterials(categories, materials, items, catalog);
        if (!missing.isEmpty()) {
            throw new BizException(QualificationErrorCode.QUALIFICATION_MATERIAL_MISSING,
                    "证明材料不齐，还缺：" + String.join("；", missing));
        }
        return new CheckedSubmission(categories, brands, materials, names(submission.affiliates()),
                categories.stream().anyMatch(ApplicationCategory::steel),
                categories.stream().anyMatch(category -> !category.steel()));
    }

    /**
     * 核对“资格变更”（增加资格大类）申报的内容：大类和自产品名的规则和首次申请一样；材料只收分大类的清单项，
     * 每个要增加的大类按清单交齐自产证明。营业执照、品牌这些不分大类的材料和品牌已经在资格里，不用再交。
     *
     * @throws BizException 3755 大类不对；3756 品名不对；3758 材料和清单对不上（含交了不分大类的项）；3757 材料不齐
     */
    public static QualificationChangeApplications.CheckedChange validateChange(List<DeclaredCategory> declared,
            List<DeclaredMaterial> materials, Map<String, CategoryOption> catalog, Collection<MaterialItem> items,
            Map<Long, QualificationMaterial> files, long enterpriseId) {
        List<ApplicationCategory> categories = checkCategories(declared, catalog);
        Map<String, ApplicationCategory> byCode = new LinkedHashMap<>();
        categories.forEach(category -> byCode.put(category.categoryCode(), category));
        List<DeclaredMaterial> checked = checkMaterials(materials, byCode, items, files, enterpriseId);
        if (checked.stream().anyMatch(material -> material.categoryCode() == null)) {
            throw new BizException(QualificationErrorCode.QUALIFICATION_MATERIAL_INVALID,
                    "增加资格品类只交各品类的自产证明");
        }
        List<String> missing = missingMaterials(categories, checked,
                items.stream().filter(MaterialItem::perCategory).toList(), catalog);
        if (!missing.isEmpty()) {
            throw new BizException(QualificationErrorCode.QUALIFICATION_MATERIAL_MISSING,
                    "证明材料不齐，还缺：" + String.join("；", missing));
        }
        return new QualificationChangeApplications.CheckedChange(categories, checked,
                categories.stream().anyMatch(ApplicationCategory::steel),
                categories.stream().anyMatch(category -> !category.steel()));
    }

    private static List<ApplicationCategory> checkCategories(List<DeclaredCategory> declared,
            Map<String, CategoryOption> catalog) {
        if (declared.isEmpty() || declared.size() > MAX_CATEGORIES) {
            throw new BizException(QualificationErrorCode.QUALIFICATION_CATEGORY_INVALID);
        }
        Set<String> seen = new HashSet<>();
        List<ApplicationCategory> checked = new ArrayList<>();
        for (DeclaredCategory category : declared) {
            CategoryOption option = category == null ? null : catalog.get(category.categoryCode());
            if (option == null || !option.enabled() || !seen.add(option.code())) {
                throw new BizException(QualificationErrorCode.QUALIFICATION_CATEGORY_INVALID);
            }
            checked.add(new ApplicationCategory(option.code(), option.steel(),
                    ownProducts(category.productIds(), option), null, List.of()));
        }
        return checked;
    }

    /** 一个大类下选的自产品名：至少一个，不重复，都属于这个大类并且在用。 */
    static List<Long> ownProducts(List<Long> productIds, CategoryOption option) {
        if (productIds.isEmpty() || productIds.size() > MAX_PRODUCTS_PER_CATEGORY) {
            throw new BizException(QualificationErrorCode.QUALIFICATION_PRODUCT_INVALID);
        }
        Set<Long> seen = new LinkedHashSet<>();
        for (Long productId : productIds) {
            Optional<ProductOption> product = productId == null ? Optional.empty() : option.product(productId);
            if (product.isEmpty() || !product.get().enabled() || !seen.add(productId)) {
                throw new BizException(QualificationErrorCode.QUALIFICATION_PRODUCT_INVALID);
            }
        }
        return List.copyOf(seen);
    }

    private static List<DeclaredBrand> checkBrands(List<DeclaredBrand> brands, Set<String> declaredCodes) {
        if (brands.isEmpty() || brands.size() > MAX_BRANDS) {
            throw new BizException(QualificationErrorCode.QUALIFICATION_BRAND_INVALID);
        }
        Set<String> seen = new HashSet<>();
        List<DeclaredBrand> checked = new ArrayList<>();
        for (DeclaredBrand brand : brands) {
            String name = brand == null || brand.name() == null ? "" : brand.name().trim();
            if (name.isEmpty() || name.length() > MAX_BRAND_NAME_LENGTH || brand.proofType() == null
                    || !seen.add(ApplicationBrand.nameKey(name)) || brand.categoryCodes().isEmpty()
                    || !declaredCodes.containsAll(brand.categoryCodes())
                    || new HashSet<>(brand.categoryCodes()).size() != brand.categoryCodes().size()) {
                throw new BizException(QualificationErrorCode.QUALIFICATION_BRAND_INVALID);
            }
            List<String> aliases = brand.aliases().stream().filter(alias -> alias != null && !alias.isBlank())
                    .map(String::trim).distinct().toList();
            if (aliases.size() > MAX_ALIASES
                    || aliases.stream().anyMatch(alias -> alias.length() > MAX_BRAND_NAME_LENGTH
                            || alias.contains("\n"))) {
                throw new BizException(QualificationErrorCode.QUALIFICATION_BRAND_INVALID);
            }
            checked.add(new DeclaredBrand(name, brand.categoryCodes(), brand.proofType(), aliases));
        }
        return checked;
    }

    private static List<DeclaredMaterial> checkMaterials(List<DeclaredMaterial> materials,
            Map<String, ApplicationCategory> declared, Collection<MaterialItem> items,
            Map<Long, QualificationMaterial> files, long enterpriseId) {
        if (materials.size() > MAX_MATERIALS) {
            throw new BizException(QualificationErrorCode.QUALIFICATION_MATERIAL_INVALID);
        }
        Map<Long, MaterialItem> byId = new HashMap<>();
        items.forEach(item -> byId.put(item.itemId(), item));
        Set<Long> seen = new HashSet<>();
        List<DeclaredMaterial> checked = new ArrayList<>();
        for (DeclaredMaterial material : materials) {
            QualificationMaterial file = material == null ? null : files.get(material.materialId());
            MaterialItem item = material == null ? null : byId.get(material.itemId());
            if (file == null || file.enterpriseId() != enterpriseId || item == null || !item.enabled()
                    || !seen.add(material.materialId())) {
                throw new BizException(QualificationErrorCode.QUALIFICATION_MATERIAL_INVALID);
            }
            String code = material.categoryCode() == null || material.categoryCode().isBlank() ? null
                    : material.categoryCode();
            if (item.perCategory()) {
                ApplicationCategory category = code == null ? null : declared.get(code);
                if (category == null || !item.appliesTo(category.steel())) {
                    throw new BizException(QualificationErrorCode.QUALIFICATION_MATERIAL_INVALID);
                }
            } else if (code != null) {
                throw new BizException(QualificationErrorCode.QUALIFICATION_MATERIAL_INVALID);
            }
            checked.add(new DeclaredMaterial(material.materialId(), material.itemId(), code));
        }
        return checked;
    }

    /**
     * 按材料清单，这次申报还缺哪些材料。一项一句话，给人看的；不缺是空的。
     *
     * <p>清单里启用的项才算：必传的每一项都要有；同组任选其一的每组至少一份；分大类的项对每个适用的申报大类分别算。
     * 另外不管清单怎么配，每个申报的大类至少要有一份指明给它的材料（SM-01：每个大类有证明材料）。
     */
    public static List<String> missingMaterials(List<ApplicationCategory> categories,
            List<DeclaredMaterial> materials, Collection<MaterialItem> items, Map<String, CategoryOption> catalog) {
        Set<String> provided = new HashSet<>();
        Set<String> coveredCategories = new HashSet<>();
        for (DeclaredMaterial material : materials) {
            provided.add(slot(material.itemId(), material.categoryCode()));
            if (material.categoryCode() != null) {
                coveredCategories.add(material.categoryCode());
            }
        }
        List<MaterialItem> enabled = items.stream().filter(MaterialItem::enabled)
                .sorted((a, b) -> a.sortNo() != b.sortNo() ? Integer.compare(a.sortNo(), b.sortNo())
                        : Long.compare(a.itemId(), b.itemId()))
                .toList();
        List<String> missing = new ArrayList<>();
        missing.addAll(missingIn(enabled.stream().filter(item -> !item.perCategory()).toList(), null, "", provided));
        for (ApplicationCategory category : categories) {
            CategoryOption option = catalog.get(category.categoryCode());
            String name = option == null ? category.categoryCode() : option.name();
            List<String> own = missingIn(
                    enabled.stream().filter(item -> item.perCategory() && item.appliesTo(category.steel())).toList(),
                    category.categoryCode(), name + "：", provided);
            if (own.isEmpty() && !coveredCategories.contains(category.categoryCode())) {
                own = List.of(name + "：自产的证明材料");
            }
            missing.addAll(own);
        }
        return missing;
    }

    private static List<String> missingIn(List<MaterialItem> items, String categoryCode, String prefix,
            Set<String> provided) {
        List<String> missing = new ArrayList<>();
        Map<String, List<MaterialItem>> groups = new LinkedHashMap<>();
        for (MaterialItem item : items) {
            if (item.requirement() == MaterialRequirement.REQUIRED) {
                if (!provided.contains(slot(item.itemId(), categoryCode))) {
                    missing.add(prefix + item.name());
                }
            } else {
                groups.computeIfAbsent(item.groupName() == null ? item.name() : item.groupName(),
                        group -> new ArrayList<>()).add(item);
            }
        }
        groups.forEach((group, members) -> {
            if (members.stream().noneMatch(item -> provided.contains(slot(item.itemId(), categoryCode)))) {
                missing.add(prefix + group + "（任选其一）");
            }
        });
        return missing;
    }

    private static String slot(long itemId, String categoryCode) {
        return itemId + "/" + (categoryCode == null ? "" : categoryCode);
    }

    /** 人填的企业名称一类的清单：去掉首尾空白和空行、去重；太多、太长、带换行的按格式错误拒绝。 */
    public static List<String> names(List<String> raw) {
        List<String> names = raw == null ? List.of()
                : raw.stream().filter(name -> name != null && !name.isBlank()).map(String::trim).distinct().toList();
        if (names.size() > MAX_AFFILIATES || names.stream()
                .anyMatch(name -> name.length() > MAX_AFFILIATE_LENGTH || name.contains("\n"))) {
            throw new BizException(CommonErrorCode.INVALID_FIELD_FORMAT, "集团关联企业最多 " + MAX_AFFILIATES
                    + " 家，每家名称最长 " + MAX_AFFILIATE_LENGTH + " 个字符");
        }
        return names;
    }

    /** 依据必填的地方：去掉首尾空白，空的报 3761；太长报 2003（{@link EnterpriseText#optional}）。 */
    public static String requireBasis(String basis) {
        String text = EnterpriseText.optional(basis);
        if (text == null) {
            throw new BizException(QualificationErrorCode.QUALIFICATION_BASIS_REQUIRED);
        }
        return text;
    }

    /** 有效期至必须晚于今天，否则报 3765。 */
    public static LocalDate requireValidTo(LocalDate validTo, LocalDate today) {
        if (validTo == null || !validTo.isAfter(today)) {
            throw new BizException(QualificationErrorCode.QUALIFICATION_VALID_TO_INVALID);
        }
        return validTo;
    }

    /** 复核人不能是初审人（OP-25），否则报 3763。 */
    public static void requireAnotherReviewer(Long firstReviewerId, long secondReviewerId) {
        if (firstReviewerId == null || firstReviewerId == secondReviewerId) {
            throw new BizException(QualificationErrorCode.QUALIFICATION_SECOND_REVIEWER_SAME);
        }
    }

    /**
     * 初审的内容里现在还有哪些地方不满足“通过”的条件。一处一句话；都满足是空的。
     *
     * @param application 被审的申请（最近一次提交申报的内容）
     * @param command     初审的内容
     * @param catalog     申报的大类在品类树里现在的情况
     *
     * <p>“资格变更”的申请只增加大类：没有品牌要关联，有效期跟着资格现在的走，所以这两处不查。
     */
    public static List<String> firstPassBlockers(ApplicationView application, FirstReviewCommand command,
            Map<String, CategoryOption> catalog, LocalDate today) {
        List<String> blockers = new ArrayList<>();

        Map<Long, MaterialVerdict> verdicts = new HashMap<>();
        for (MaterialCheck check : command.materials()) {
            verdicts.put(check.materialId(), check.verdict());
        }
        if (application.materials().stream()
                .anyMatch(material -> verdicts.get(material.materialId()) != MaterialVerdict.MATCHED)) {
            blockers.add("证明材料要逐项核对，并且都相符");
        }

        for (ReviewCheck check : ReviewCheck.values()) {
            if (!Boolean.TRUE.equals(command.checks().get(check))) {
                blockers.add("审核内容“" + check.label() + "”要给出结论，并且满足");
            }
        }

        Map<String, CategoryConclusion> conclusions = new HashMap<>();
        for (CategoryConclusion conclusion : command.categories()) {
            conclusions.put(conclusion.categoryCode(), conclusion);
        }
        Set<String> registered = new HashSet<>();
        for (ApplicationCategory category : application.categories()) {
            CategoryConclusion conclusion = conclusions.get(category.categoryCode());
            CategoryOption option = catalog.get(category.categoryCode());
            String name = option == null ? category.categoryCode() : option.name();
            if (conclusion == null || conclusion.decision() == null) {
                blockers.add("资格品类“" + name + "”还没有给出登记或不登记的结论");
            } else if (conclusion.decision() == CategoryDecision.REGISTER) {
                registered.add(category.categoryCode());
                if (option == null || !option.enabled()) {
                    blockers.add("资格品类“" + name + "”在品类里不存在或已停用，不能登记");
                } else if (!validProducts(conclusion.productIds(), option)) {
                    blockers.add("登记的资格品类“" + name + "”要有核实的自产品名，且品名属于这个品类并且在用");
                }
            }
        }
        if (registered.isEmpty()) {
            blockers.add("至少登记一个资格品类");
        }

        if (application.application().change()) {
            return blockers;
        }

        Map<Long, Boolean> links = new HashMap<>();
        for (BrandLink link : command.brands()) {
            links.put(link.brandId(), link.link());
        }
        boolean linked = false;
        for (ApplicationBrand brand : application.brands()) {
            Boolean link = links.get(brand.brandId());
            if (link == null) {
                blockers.add("品牌“" + brand.brandName() + "”还没有决定关联不关联");
            } else if (link) {
                linked = true;
                if (brand.categoryCodes().stream().noneMatch(registered::contains)) {
                    blockers.add("关联的品牌“" + brand.brandName() + "”适用的大类都不在登记的资格品类里");
                }
            }
        }
        if (!linked) {
            blockers.add("至少关联一个品牌");
        }

        if (command.validTo() == null || !command.validTo().isAfter(today)) {
            blockers.add("有效期至须晚于今天");
        }
        return blockers;
    }

    private static boolean validProducts(List<Long> productIds, CategoryOption option) {
        if (productIds.isEmpty() || productIds.size() > MAX_PRODUCTS_PER_CATEGORY
                || new HashSet<>(productIds).size() != productIds.size()) {
            return false;
        }
        return productIds.stream().allMatch(productId -> productId != null
                && option.product(productId).map(ProductOption::enabled).orElse(false));
    }

    /**
     * 这一档提醒该不该发：离到期还有 remaining 天，提醒的档位是 thresholds（例如 60、30、7），已经发到 reminded 这一档。
     *
     * @return 现在该发的那一档；不用发为空
     */
    public static Optional<Integer> dueReminder(long remaining, Collection<Integer> thresholds, Integer reminded) {
        if (remaining < 0) {
            return Optional.empty();
        }
        Optional<Integer> due = thresholds.stream().filter(days -> remaining <= days).min(Integer::compare);
        return due.filter(days -> reminded == null || days < reminded);
    }

    /** 从 today 到 validTo 还有几天（当天到期是 0，过了是负数）；没有有效期为 null。 */
    public static Long remainingDays(LocalDate validTo, LocalDate today) {
        return validTo == null ? null : ChronoUnit.DAYS.between(today, validTo);
    }

    /**
     * 核对过的申报内容。
     *
     * @param hasSteel    申报的大类里有没有钢材
     * @param hasNonSteel 申报的大类里有没有非钢材
     */
    public record CheckedSubmission(List<ApplicationCategory> categories, List<DeclaredBrand> brands,
            List<DeclaredMaterial> materials, List<String> affiliates, boolean hasSteel, boolean hasNonSteel) {
    }
}
