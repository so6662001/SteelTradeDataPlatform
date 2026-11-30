package com.sdp.masterdata.mill;

import com.sdp.common.audit.AuditAction;
import com.sdp.common.audit.AuditEvent;
import com.sdp.common.audit.AuditLogger;
import com.sdp.common.audit.AuditValues;
import com.sdp.common.error.BizException;
import com.sdp.common.id.IdGenerator;
import com.sdp.masterdata.category.CategoryDirectory;
import com.sdp.masterdata.category.CategoryDirectory.CategoryFacts;
import com.sdp.masterdata.material.MatchText;
import com.sdp.masterdata.material.MaterialChangeContext;
import com.sdp.masterdata.material.MaterialChangeLogEntry;
import com.sdp.masterdata.material.MaterialChangeLogEntry.Action;
import com.sdp.masterdata.material.MaterialChangeLogEntry.ObjectType;
import com.sdp.masterdata.material.MaterialErrorCode;
import com.sdp.masterdata.material.MaterialStatus;
import com.sdp.masterdata.material.persistence.biz.JdbcMaterialChangeLogStore;
import com.sdp.masterdata.mill.MillChange.CreateBrand;
import com.sdp.masterdata.mill.MillChange.CreateMill;
import com.sdp.masterdata.mill.MillChange.LinkBrand;
import com.sdp.masterdata.mill.MillChange.SaveBrandMatching;
import com.sdp.masterdata.mill.MillChange.UnlinkBrand;
import com.sdp.masterdata.mill.MillChange.UpdateBrand;
import com.sdp.masterdata.mill.MillChange.UpdateMill;
import com.sdp.masterdata.mill.persistence.biz.JdbcMillStore;
import com.sdp.masterdata.mill.persistence.biz.JdbcMillStore.BrandWord;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 生产厂家与品牌的改动：校验和生效（US-O12、MD-31、PG-O07“生产厂家与品牌”）。
 *
 * <p><b>这里没有、也不要加“直接改直接生效”的页面接口。</b>PG-O07 规定全部对象的编辑流程统一为
 * “保存草稿 → 影响评估 → 填写原因和生效日期后提交 → 另一人复核 → 到生效日期生效”（MD-29，状态机 SM-25），
 * 那是主数据变更流程（T-M1-05）的事。品牌和企业的关联更是这样：关联错了，一家厂家会把别家的品牌看成本厂品牌，
 * 是披露事故（MD-31 第 4 点：变更须双人复核）。这个类只给变更流程两个模块内的入口：
 * <ul>
 *   <li>{@link #check}：按现在的数据把规则走一遍，不改任何东西。保存草稿、提交、复核通过时都可以调；</li>
 *   <li>{@link #apply}：到生效日期时调。重新把规则走一遍（提交以后数据可能变了），然后在一个业务库事务里改数据、
 *       写变更日志；事务外面包着审计（先留痕，再动手）；提交以后发领域事件。</li>
 * </ul>
 *
 * <p>同时进行的两个变更：品牌、生产厂家这一行带着读出来时的版本号改（只改别名、适用的大类也会把版本号加 1），
 * 后到的那个改不到行；两个变更在同一个大类里抢同一个词、抢同一个生产厂家名称由唯一键兜底。
 * 都报“数据已经被别的变更改过”，重新校验就能看到具体撞在哪里。规则见 {@link MillRules}。
 *
 * <p>和企业、资格的关系：品牌的归属只记一个货袋子的企业标识，这里不读企业表；
 * “这家企业有没有厂家资格”问 {@link QualifiedCategoryLookup}。关联时只要求企业至少有一个有效的资格大类，
 * 不要求资格大类和品牌适用的大类有交集〔自行决定〕：没有交集的关联不会让任何品牌变成本厂品牌（判断时还要再看一次资格大类），
 * 而资格大类以后可能扩。企业后来失去资格，关联不会自动解除，但从那时起它名下的品牌都不再算本厂品牌。
 */
public class MillChangeService {

    static final String AUDIT_MILL = "MILL";
    static final String AUDIT_BRAND = "MILL_BRAND";

    private final JdbcMillStore store;
    private final JdbcMaterialChangeLogStore changeLogs;
    private final CategoryDirectory categories;
    private final QualifiedCategoryLookup qualifications;
    private final TransactionTemplate bizTransaction;
    private final IdGenerator idGenerator;
    private final AuditLogger auditLogger;
    private final ApplicationEventPublisher events;

    public MillChangeService(JdbcMillStore store, JdbcMaterialChangeLogStore changeLogs, CategoryDirectory categories,
            QualifiedCategoryLookup qualifications, TransactionTemplate bizTransaction, IdGenerator idGenerator,
            AuditLogger auditLogger, ApplicationEventPublisher events) {
        this.store = store;
        this.changeLogs = changeLogs;
        this.categories = categories;
        this.qualifications = qualifications;
        this.bizTransaction = bizTransaction;
        this.idGenerator = idGenerator;
        this.auditLogger = auditLogger;
        this.events = events;
    }

    /**
     * 生效以后的结果。
     *
     * @param millId  涉及的生产厂家；只涉及“无品牌”时为 null
     * @param brandId 涉及的品牌；只涉及生产厂家时为 null
     */
    public record Outcome(Long millId, Long brandId) {
    }

    /** 按现在的数据校验一个改动，不合规则就抛出带 {@link MaterialErrorCode} 的异常。不改任何东西。 */
    public void check(MillChange change) {
        plan(change);
    }

    /**
     * 让一个改动生效。操作主体要么是登录的人，要么由调用方用 {@code AuditActors.runAs} 指定（定时任务），都没有时审计会拒绝。
     */
    public Outcome apply(MillChange change, MaterialChangeContext context) {
        Objects.requireNonNull(context, "context");
        Plan plan = plan(change);
        AuditEvent.Builder event = AuditEvent.of(AuditAction.MASTER_DATA_CHANGE).object(plan.auditType, plan.objectId)
                .summary(plan.summary).reason(context.reason()).refNo(context.changeRef())
                .before(plan.before).after(plan.after);
        if (plan.targetEnterpriseId != null) {
            event.targetEnterprise(plan.targetEnterpriseId);
        }
        auditLogger.run(event.build(), operation -> {
            try {
                bizTransaction.executeWithoutResult(tx -> {
                    plan.writes.accept(context);
                    changeLogs.insert(new MaterialChangeLogEntry(idGenerator.nextId(), plan.objectType,
                            Long.toString(plan.objectId), plan.objectName, plan.action, plan.content,
                            context.impact(), context.changeRef(), context.operatorName(), null),
                            context.operatorId());
                });
            } catch (DuplicateKeyException e) {
                throw new BizException(MaterialErrorCode.STATE_CHANGED, MaterialErrorCode.STATE_CHANGED.message(), e);
            }
        });
        plan.events.forEach(events::publishEvent);
        return plan.outcome;
    }

    // ---------------------------------------------------------------- 一个改动要做的事

    /** 校验过的一个改动：怎么留痕、在事务里写什么、变更日志怎么写、提交以后发什么事件。 */
    private static final class Plan {
        private String auditType;
        private ObjectType objectType;
        private long objectId;
        private String objectName;
        private String summary;
        private Action action;
        private String content;
        /** 审计里的“涉及的企业”：品牌关联、解除关联时是那家企业。 */
        private Long targetEnterpriseId;
        private AuditValues before = AuditValues.none();
        private AuditValues after = AuditValues.none();
        private Consumer<MaterialChangeContext> writes;
        private final List<MillEvent> events = new ArrayList<>();
        private Outcome outcome;
    }

    private Plan plan(MillChange change) {
        Objects.requireNonNull(change, "change");
        if (change instanceof CreateMill c) {
            return planCreateMill(c);
        }
        if (change instanceof UpdateMill c) {
            return planUpdateMill(c);
        }
        if (change instanceof CreateBrand c) {
            return planCreateBrand(c);
        }
        if (change instanceof SaveBrandMatching c) {
            return planMatching(c);
        }
        if (change instanceof UpdateBrand c) {
            return planUpdateBrand(c);
        }
        if (change instanceof LinkBrand c) {
            return planLink(c);
        }
        return planUnlink((UnlinkBrand) change);
    }

    // ---------------------------------------------------------------- 生产厂家

    private Plan planCreateMill(CreateMill c) {
        String name = MillRules.millName(c.name());
        String norm = MatchText.normalize(name);
        if (store.findMillByNorm(norm).isPresent()) {
            throw new BizException(MaterialErrorCode.MILL_CONFLICT);
        }
        Mill mill = new Mill(idGenerator.nextId(), name, MillRules.groupName(c.groupName()), 0);

        Plan plan = millPlan(mill, Action.CREATE, "新增生产厂家");
        plan.after = millValues(mill);
        plan.content = "新增生产厂家“" + name + "”" + (mill.groupName() == null ? "" : "（所属集团 " + mill.groupName() + "）");
        plan.writes = ctx -> store.insertMill(mill, norm, ctx.operatorId());
        return plan;
    }

    private Plan planUpdateMill(UpdateMill c) {
        Mill current = store.findMill(c.millId())
                .orElseThrow(() -> new BizException(MaterialErrorCode.MILL_NOT_FOUND));
        String name = MillRules.millName(c.name());
        String norm = MatchText.normalize(name);
        Mill next = new Mill(current.millId(), name, MillRules.groupName(c.groupName()), current.rowVersion());
        List<String> parts = new ArrayList<>();
        if (!current.name().equals(next.name())) {
            if (store.findMillByNorm(norm).filter(other -> other.millId() != current.millId()).isPresent()) {
                throw new BizException(MaterialErrorCode.MILL_CONFLICT);
            }
            parts.add("名称从“" + current.name() + "”改成“" + next.name() + "”");
        }
        if (!Objects.equals(current.groupName(), next.groupName())) {
            parts.add("所属集团从“" + orEmpty(current.groupName()) + "”改成“" + orEmpty(next.groupName()) + "”");
        }
        if (parts.isEmpty()) {
            throw new BizException(MaterialErrorCode.NO_CHANGE);
        }

        Plan plan = millPlan(next, Action.UPDATE, "修改生产厂家");
        plan.before = millValues(current);
        plan.after = millValues(next);
        plan.content = current.name() + "：" + String.join("；", parts);
        plan.writes = ctx -> {
            if (!store.updateMill(next, norm, current.rowVersion(), ctx.operatorId())) {
                throw new BizException(MaterialErrorCode.STATE_CHANGED);
            }
        };
        return plan;
    }

    private static Plan millPlan(Mill mill, Action action, String summary) {
        Plan plan = new Plan();
        plan.auditType = AUDIT_MILL;
        plan.objectType = ObjectType.MILL;
        plan.objectId = mill.millId();
        plan.objectName = mill.name();
        plan.action = action;
        plan.summary = summary;
        plan.events.add(new MillEvent.MillChanged(mill.millId(), action));
        plan.outcome = new Outcome(mill.millId(), null);
        return plan;
    }

    // ---------------------------------------------------------------- 品牌

    private Plan planCreateBrand(CreateBrand c) {
        Mill mill = store.findMill(c.millId()).orElseThrow(() -> new BizException(MaterialErrorCode.MILL_NOT_FOUND));
        String name = MillRules.brandName(c.name());
        List<String> aliases = MillRules.brandAliases(name, false, c.aliases());
        List<String> codes = MillRules.categoryCodes(c.categoryCodes());
        Map<String, CategoryFacts> facts = requireCategories(codes);
        long brandId = idGenerator.nextId();
        Brand brand = new Brand(brandId, mill.millId(), name, false, null, null, MillRules.linkNote(c.linkNote()),
                MaterialStatus.ENABLED, 0);
        List<BrandWord> words = words(brandId, name, aliases, codes);
        requireFree(words, brandId, facts);
        List<Long> scopeIds = ids(codes.size());

        Plan plan = brandPlan(brand, Action.CREATE, "新增品牌");
        plan.after = brandValues(brand, mill, codes, aliases);
        plan.content = "在生产厂家“" + mill.name() + "”名下新增品牌“" + name + "”，适用的大类：" + categoryNames(codes, facts)
                + (aliases.isEmpty() ? "" : "；别名：" + String.join("、", aliases));
        plan.writes = ctx -> {
            store.insertBrand(brand, ctx.operatorId());
            store.replaceCategories(brandId, codes, scopeIds, ctx.operatorId());
            store.replaceWords(brandId, words, ctx.operatorId());
        };
        plan.events.add(new MillEvent.BrandChanged(brandId, codes, Action.CREATE));
        return plan;
    }

    private Plan planMatching(SaveBrandMatching c) {
        Brand current = requireBrand(c.brandId());
        Mill mill = millOf(current);
        List<String> aliases = MillRules.brandAliases(current.name(), current.standardValue(), c.aliases());
        List<String> codes = MillRules.categoryCodes(c.categoryCodes());

        List<String> oldCodes = store.categoriesOf(List.of(current.brandId())).getOrDefault(current.brandId(), List.of());
        List<String> oldAliases = aliasesOf(current.brandId());
        List<String> addedCodes = codes.stream().filter(code -> !oldCodes.contains(code)).toList();
        List<String> removedCodes = oldCodes.stream().filter(code -> !codes.contains(code)).toList();
        List<String> addedAliases = aliases.stream().filter(alias -> !oldAliases.contains(alias)).toList();
        List<String> removedAliases = oldAliases.stream().filter(alias -> !aliases.contains(alias)).toList();
        if (addedCodes.isEmpty() && removedCodes.isEmpty() && addedAliases.isEmpty() && removedAliases.isEmpty()) {
            throw new BizException(MaterialErrorCode.NO_CHANGE);
        }
        // 新加的大类要在品类树里；原来就有、现在留着的大类不再核对（大类后来停用了也不妨碍保存别名）
        Set<String> allCodes = new LinkedHashSet<>(codes);
        allCodes.addAll(oldCodes);
        Map<String, CategoryFacts> facts = categories.lookup(allCodes);
        for (String code : addedCodes) {
            if (!facts.containsKey(code)) {
                throw new BizException(MaterialErrorCode.BRAND_CATEGORY_INVALID,
                        MaterialErrorCode.BRAND_CATEGORY_INVALID.message() + "：" + code);
            }
        }
        List<BrandWord> words = words(current.brandId(), current.name(), aliases, codes);
        requireFree(words, current.brandId(), facts);
        List<Long> scopeIds = ids(codes.size());

        List<String> parts = new ArrayList<>();
        if (!addedCodes.isEmpty()) {
            parts.add("适用的大类加了 " + categoryNames(addedCodes, facts));
        }
        if (!removedCodes.isEmpty()) {
            parts.add("适用的大类去掉了 " + categoryNames(removedCodes, facts));
        }
        if (!addedAliases.isEmpty()) {
            parts.add("别名加了 " + String.join("、", addedAliases));
        }
        if (!removedAliases.isEmpty()) {
            parts.add("别名去掉了 " + String.join("、", removedAliases));
        }
        Plan plan = brandPlan(current, Action.ALIAS, "保存品牌适用的大类和别名");
        plan.before = brandValues(current, mill, oldCodes, oldAliases);
        plan.after = brandValues(current, mill, codes, aliases);
        plan.content = brandLabel(current, mill) + "：" + String.join("；", parts);
        plan.writes = ctx -> {
            if (!store.touchBrand(current.brandId(), current.rowVersion(), ctx.operatorId())) {
                throw new BizException(MaterialErrorCode.STATE_CHANGED);
            }
            store.replaceCategories(current.brandId(), codes, scopeIds, ctx.operatorId());
            store.replaceWords(current.brandId(), words, ctx.operatorId());
        };
        plan.events.add(new MillEvent.BrandChanged(current.brandId(), List.copyOf(allCodes), Action.ALIAS));
        return plan;
    }

    private Plan planUpdateBrand(UpdateBrand c) {
        Brand current = requireBrand(c.brandId());
        Mill mill = millOf(current);
        if (c.status() == null) {
            throw MillRules.invalid("要写明改完以后是启用还是停用");
        }
        String note = MillRules.linkNote(c.linkNote());
        if (current.standardValue() && (c.status() != MaterialStatus.ENABLED || note != null)) {
            throw new BizException(MaterialErrorCode.NO_BRAND_PROTECTED,
                    MaterialErrorCode.NO_BRAND_PROTECTED.message() + "：只能维护它的别名和适用的大类");
        }
        if (current.linked() && note != null) {
            throw MillRules.invalid("已经关联企业的品牌不写“没有关联的说明”");
        }
        Brand next = new Brand(current.brandId(), current.millId(), current.name(), current.standardValue(),
                current.ownerEnterpriseId(), current.ownerBasis(), note, c.status(), current.rowVersion());
        List<String> parts = new ArrayList<>();
        boolean statusChanged = current.status() != next.status();
        if (statusChanged) {
            parts.add(next.enabled() ? "启用" : "停用");
        }
        if (!Objects.equals(current.linkNote(), next.linkNote())) {
            parts.add("没有关联的说明从“" + orEmpty(current.linkNote()) + "”改成“" + orEmpty(next.linkNote()) + "”");
        }
        if (parts.isEmpty()) {
            throw new BizException(MaterialErrorCode.NO_CHANGE);
        }
        List<String> codes = store.categoriesOf(List.of(current.brandId())).getOrDefault(current.brandId(), List.of());
        List<String> aliases = aliasesOf(current.brandId());
        // 只动了状态的记成启用、停用，别的记成修改
        Action action = statusChanged && parts.size() == 1 ? (next.enabled() ? Action.ENABLE : Action.DISABLE)
                : Action.UPDATE;

        Plan plan = brandPlan(next, action, switch (action) {
            case ENABLE -> "启用品牌";
            case DISABLE -> "停用品牌";
            default -> "修改品牌";
        });
        plan.before = brandValues(current, mill, codes, aliases);
        plan.after = brandValues(next, mill, codes, aliases);
        plan.content = brandLabel(current, mill) + "：" + String.join("；", parts);
        // 停用、启用一个已经关联的品牌，会改变那家企业有哪些本厂品牌
        plan.targetEnterpriseId = statusChanged ? current.ownerEnterpriseId() : null;
        plan.writes = ctx -> {
            if (!store.updateBrand(next, current.rowVersion(), ctx.operatorId())) {
                throw new BizException(MaterialErrorCode.STATE_CHANGED);
            }
        };
        plan.events.add(new MillEvent.BrandChanged(current.brandId(), codes, action));
        return plan;
    }

    private Plan planLink(LinkBrand c) {
        Brand current = requireBrand(c.brandId());
        Mill mill = millOf(current);
        if (current.standardValue()) {
            throw new BizException(MaterialErrorCode.NO_BRAND_PROTECTED,
                    MaterialErrorCode.NO_BRAND_PROTECTED.message() + "：它不关联任何企业，永远计入“其他品牌”");
        }
        long enterpriseId = MillRules.enterpriseId(c.ownerEnterpriseId());
        String basis = MillRules.ownerBasis(c.ownerBasis());
        if (!current.enabled()) {
            throw new BizException(MaterialErrorCode.BRAND_DISABLED,
                    MaterialErrorCode.BRAND_DISABLED.message() + "，要先启用再关联");
        }
        if (Objects.equals(current.ownerEnterpriseId(), enterpriseId) && basis.equals(current.ownerBasis())) {
            throw new BizException(MaterialErrorCode.NO_CHANGE);
        }
        Set<String> qualified = qualifications.qualifiedCategoryCodes(enterpriseId);
        if (qualified == null || qualified.isEmpty()) {
            throw new BizException(MaterialErrorCode.BRAND_OWNER_NOT_QUALIFIED);
        }
        Brand next = new Brand(current.brandId(), current.millId(), current.name(), false, enterpriseId, basis, null,
                current.status(), current.rowVersion());
        List<String> codes = store.categoriesOf(List.of(current.brandId())).getOrDefault(current.brandId(), List.of());
        List<String> aliases = aliasesOf(current.brandId());

        Plan plan = brandPlan(next, Action.LINK, current.linked()
                && !Objects.equals(current.ownerEnterpriseId(), enterpriseId) ? "品牌改关联到另一家企业" : "品牌关联到企业");
        plan.before = brandValues(current, mill, codes, aliases);
        plan.after = brandValues(next, mill, codes, aliases);
        plan.targetEnterpriseId = enterpriseId;
        plan.content = brandLabel(current, mill) + "：" + (current.linked()
                ? "归属从企业 " + current.ownerEnterpriseId() + " 改成企业 " + enterpriseId
                : "关联到企业 " + enterpriseId) + "，归属依据：" + basis;
        plan.writes = ctx -> {
            if (!store.updateBrand(next, current.rowVersion(), ctx.operatorId())) {
                throw new BizException(MaterialErrorCode.STATE_CHANGED);
            }
        };
        plan.events.add(new MillEvent.BrandOwnerChanged(current.brandId(), current.ownerEnterpriseId(), enterpriseId));
        return plan;
    }

    private Plan planUnlink(UnlinkBrand c) {
        Brand current = requireBrand(c.brandId());
        Mill mill = millOf(current);
        String note = MillRules.linkNote(c.linkNote());
        if (!current.linked()) {
            throw new BizException(MaterialErrorCode.NO_CHANGE, MaterialErrorCode.NO_CHANGE.message() + "：品牌本来就没有关联企业");
        }
        Brand next = new Brand(current.brandId(), current.millId(), current.name(), false, null, null, note,
                current.status(), current.rowVersion());
        List<String> codes = store.categoriesOf(List.of(current.brandId())).getOrDefault(current.brandId(), List.of());
        List<String> aliases = aliasesOf(current.brandId());

        Plan plan = brandPlan(next, Action.UNLINK, "品牌解除和企业的关联");
        plan.before = brandValues(current, mill, codes, aliases);
        plan.after = brandValues(next, mill, codes, aliases);
        plan.targetEnterpriseId = current.ownerEnterpriseId();
        plan.content = brandLabel(current, mill) + "：解除和企业 " + current.ownerEnterpriseId() + " 的关联"
                + (note == null ? "" : "（" + note + "）");
        plan.writes = ctx -> {
            if (!store.updateBrand(next, current.rowVersion(), ctx.operatorId())) {
                throw new BizException(MaterialErrorCode.STATE_CHANGED);
            }
        };
        plan.events.add(new MillEvent.BrandOwnerChanged(current.brandId(), current.ownerEnterpriseId(), null));
        return plan;
    }

    private static Plan brandPlan(Brand brand, Action action, String summary) {
        Plan plan = new Plan();
        plan.auditType = AUDIT_BRAND;
        plan.objectType = ObjectType.BRAND;
        plan.objectId = brand.brandId();
        plan.objectName = brand.name();
        plan.action = action;
        plan.summary = summary;
        plan.outcome = new Outcome(brand.millId(), brand.brandId());
        return plan;
    }

    // ---------------------------------------------------------------- 公共

    private Brand requireBrand(long brandId) {
        return store.findBrand(brandId).orElseThrow(() -> new BizException(MaterialErrorCode.BRAND_NOT_FOUND));
    }

    /** 品牌所属的生产厂家；“无品牌”没有。 */
    private Mill millOf(Brand brand) {
        return brand.millId() == null ? null : store.findMill(brand.millId()).orElse(null);
    }

    /** 品牌的别名，每个只留一份，按登记的先后。 */
    private List<String> aliasesOf(long brandId) {
        Set<String> aliases = new LinkedHashSet<>();
        for (BrandWord word : store.wordsOf(List.of(brandId))) {
            if (!word.name()) {
                aliases.add(word.text());
            }
        }
        return List.copyOf(aliases);
    }

    /** 这些大类都要在品类树里。 */
    private Map<String, CategoryFacts> requireCategories(List<String> codes) {
        Map<String, CategoryFacts> facts = categories.lookup(codes);
        for (String code : codes) {
            if (!facts.containsKey(code)) {
                throw new BizException(MaterialErrorCode.BRAND_CATEGORY_INVALID,
                        MaterialErrorCode.BRAND_CATEGORY_INVALID.message() + "：" + code);
            }
        }
        return facts;
    }

    /** 一个品牌的全部词：每个适用的大类里，品牌名称和每个别名各一行。 */
    private List<BrandWord> words(long brandId, String name, List<String> aliases, List<String> codes) {
        List<BrandWord> words = new ArrayList<>();
        for (String code : codes) {
            words.add(new BrandWord(idGenerator.nextId(), brandId, code, name, MatchText.normalize(name), true));
            for (String alias : aliases) {
                words.add(new BrandWord(idGenerator.nextId(), brandId, code, alias, MatchText.normalize(alias),
                        false));
            }
        }
        return words;
    }

    /**
     * 这些词在各自的大类里都还没有被别的品牌占着。停用的品牌的词也占着。
     *
     * @param ownBrandId 这些词所属的品牌：它自己已有的词不算撞
     */
    private void requireFree(List<BrandWord> words, long ownBrandId, Map<String, CategoryFacts> facts) {
        Set<String> codes = new LinkedHashSet<>();
        words.forEach(word -> codes.add(word.categoryCode()));
        for (String code : codes) {
            List<BrandWord> own = words.stream().filter(word -> word.categoryCode().equals(code)).toList();
            List<BrandWord> taken = store.findWords(code, own.stream().map(BrandWord::norm).toList()).stream()
                    .filter(word -> word.brandId() != ownBrandId).toList();
            if (taken.isEmpty()) {
                continue;
            }
            BrandWord hit = taken.get(0);
            BrandWord mine = own.stream().filter(word -> word.norm().equals(hit.norm())).findFirst().orElseThrow();
            String owner = store.findBrand(hit.brandId()).map(brand -> brandLabel(brand, millOf(brand)))
                    .orElse("别的品牌");
            CategoryFacts category = facts.get(code);
            throw new BizException(MaterialErrorCode.BRAND_WORD_CONFLICT, MaterialErrorCode.BRAND_WORD_CONFLICT.message()
                    + "：“" + mine.text() + "”在" + (category == null ? code : category.name()) + "里已经是" + owner
                    + (hit.name() ? "的名称" : "的别名"));
        }
    }

    private List<Long> ids(int count) {
        List<Long> ids = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            ids.add(idGenerator.nextId());
        }
        return ids;
    }

    private static String categoryNames(List<String> codes, Map<String, CategoryFacts> facts) {
        List<String> names = new ArrayList<>();
        for (String code : codes) {
            CategoryFacts category = facts.get(code);
            names.add(category == null ? code : category.name());
        }
        return String.join("、", names);
    }

    /** 给人看的称呼：品牌“东岳”（东岳钢铁）。 */
    private static String brandLabel(Brand brand, Mill mill) {
        return "品牌“" + brand.name() + "”" + (mill == null ? "" : "（" + mill.name() + "）");
    }

    private static String orEmpty(String text) {
        return text == null ? "空" : text;
    }

    private static AuditValues millValues(Mill m) {
        return AuditValues.builder().platformParam("名称", m.name()).platformParam("所属集团", m.groupName()).build();
    }

    private static AuditValues brandValues(Brand b, Mill mill, List<String> codes, List<String> aliases) {
        return AuditValues.builder().platformParam("品牌", b.name())
                .platformParam("所属的生产厂家", mill == null ? null : mill.name())
                .platformParam("适用的大类", codes.isEmpty() ? null : String.join(",", codes))
                .platformParam("别名", aliases.isEmpty() ? null : String.join("、", aliases))
                .platformParam("归属企业", b.ownerEnterpriseId() == null ? null : Long.toString(b.ownerEnterpriseId()))
                .platformParam("归属依据", b.ownerBasis()).platformParam("没有关联的说明", b.linkNote())
                .platformParam("状态", b.status().name()).build();
    }
}
