package com.sdp.masterdata.category;

import com.sdp.common.audit.AuditAction;
import com.sdp.common.audit.AuditEvent;
import com.sdp.common.audit.AuditLogger;
import com.sdp.common.audit.AuditValues;
import com.sdp.common.error.BizException;
import com.sdp.common.error.ErrorCode;
import com.sdp.common.id.IdGenerator;
import com.sdp.masterdata.category.CategoryChange.ChangeAcceptance;
import com.sdp.masterdata.category.CategoryChange.CompatSpec;
import com.sdp.masterdata.category.CategoryChange.CreateCategory;
import com.sdp.masterdata.category.CategoryChange.CreateProduct;
import com.sdp.masterdata.category.CategoryChange.MoveProduct;
import com.sdp.masterdata.category.CategoryChange.SaveCompatRules;
import com.sdp.masterdata.category.CategoryChange.UpdateCategory;
import com.sdp.masterdata.category.CategoryChange.UpdateProduct;
import com.sdp.masterdata.category.CategoryChangeLogEntry.Action;
import com.sdp.masterdata.category.CategoryChangeLogEntry.ObjectType;
import com.sdp.masterdata.category.persistence.biz.JdbcCategoryChangeLogStore;
import com.sdp.masterdata.category.persistence.biz.JdbcCategoryStore;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 品类树的改动：校验和生效（US-O10、US-O12、PG-O07）。
 *
 * <p><b>这里没有、也不要加“直接改直接生效”的页面接口。</b>PG-O07 规定全部对象的编辑流程统一为
 * “保存草稿 → 影响评估 → 填写原因和生效日期后提交 → 另一人复核 → 到生效日期生效”（MD-29，状态机 SM-25），
 * 那是主数据变更流程（T-M1-05）的事。这个类只给变更流程两个模块内的入口：
 * <ul>
 *   <li>{@link #check}：按现在的数据把规则走一遍，不改任何东西。保存草稿、提交、复核通过时都可以调；</li>
 *   <li>{@link #apply}：到生效日期时调。重新把规则走一遍（提交以后数据可能变了），然后在一个业务库事务里改数据、
 *       写变更日志；事务外面包着审计（先留痕，再动手）；提交以后发领域事件。</li>
 * </ul>
 * 谁能提交、谁能复核、什么时候生效、大类变更的公示期（参数 OTHER_CATEGORY_CHANGE_NOTICE_DAYS）、
 * 有厂家会失去范围时拦住，都由变更流程管，不在这里。
 *
 * <p>同时进行的两个变更：每一行带着读出来时的版本号改，后到的那个改不到行，报“数据已经被别的变更改过”；
 * 编码、名称的重复由唯一键兜底。规则见 {@link CategoryRules}。
 */
public class CategoryChangeService {

    static final String AUDIT_CATEGORY = "CATEGORY";
    static final String AUDIT_PRODUCT = "CATEGORY_PRODUCT";
    static final String AUDIT_SCOPE = "CATEGORY_SCOPE";
    /** 归口项排在各大类品名的最后。 */
    static final int LONG_TAIL_SORT_NO = 9990;
    private static final int SORT_STEP = 10;

    private final JdbcCategoryStore store;
    private final JdbcCategoryChangeLogStore changeLogs;
    private final MaterialGradeLookup materials;
    private final TransactionTemplate bizTransaction;
    private final IdGenerator idGenerator;
    private final AuditLogger auditLogger;
    private final ApplicationEventPublisher events;

    public CategoryChangeService(JdbcCategoryStore store, JdbcCategoryChangeLogStore changeLogs,
            MaterialGradeLookup materials, TransactionTemplate bizTransaction, IdGenerator idGenerator,
            AuditLogger auditLogger, ApplicationEventPublisher events) {
        this.store = store;
        this.changeLogs = changeLogs;
        this.materials = materials;
        this.bizTransaction = bizTransaction;
        this.idGenerator = idGenerator;
        this.auditLogger = auditLogger;
        this.events = events;
    }

    /**
     * 生效以后的结果。
     *
     * @param categoryId 涉及的大类（新增的、修改的；调整受理范围涉及多个时为 null）
     * @param productId  涉及的品名；不涉及品名时为 null
     */
    public record Outcome(Long categoryId, Long productId) {
    }

    /** 按现在的数据校验一个改动，不合规则就抛出带 {@link CategoryErrorCode} 的异常。不改任何东西。 */
    public void check(CategoryChange change) {
        plan(change);
    }

    /**
     * 让一个改动生效。操作主体要么是登录的人，要么由调用方用 {@code AuditActors.runAs} 指定（定时任务），都没有时审计会拒绝。
     */
    public Outcome apply(CategoryChange change, ChangeContext context) {
        Objects.requireNonNull(context, "context");
        Plan plan = plan(change);
        AuditEvent event = AuditEvent.of(AuditAction.MASTER_DATA_CHANGE).object(plan.auditType, plan.auditId)
                .summary(plan.summary).reason(context.reason()).refNo(context.changeRef())
                .before(plan.before).after(plan.after).build();
        auditLogger.run(event, operation -> {
            try {
                bizTransaction.executeWithoutResult(tx -> {
                    plan.writes.accept(context);
                    for (LogLine line : plan.logs) {
                        changeLogs.insert(new CategoryChangeLogEntry(idGenerator.nextId(), line.type,
                                Long.toString(line.id), line.name, line.action, line.content, context.impact(),
                                context.changeRef(), context.operatorName(), null), context.operatorId());
                    }
                });
            } catch (DuplicateKeyException e) {
                throw new BizException(plan.onDuplicate, plan.onDuplicate.message(), e);
            }
        });
        plan.events.forEach(events::publishEvent);
        return plan.outcome;
    }

    // ---------------------------------------------------------------- 一个改动要做的事

    /** 变更日志的一行。 */
    private record LogLine(ObjectType type, long id, String name, Action action, String content) {
    }

    /** 校验过的一个改动：怎么留痕、在事务里写什么、提交以后发什么事件。 */
    private static final class Plan {
        private String auditType;
        private String auditId;
        private String summary;
        private AuditValues before = AuditValues.none();
        private AuditValues after = AuditValues.none();
        private Consumer<ChangeContext> writes;
        private final List<LogLine> logs = new ArrayList<>();
        private final List<CategoryEvent> events = new ArrayList<>();
        private ErrorCode onDuplicate = CategoryErrorCode.STATE_CHANGED;
        private Outcome outcome;
    }

    private Plan plan(CategoryChange change) {
        Objects.requireNonNull(change, "change");
        if (change instanceof CreateCategory c) {
            return planCreateCategory(c);
        }
        if (change instanceof UpdateCategory c) {
            return planUpdateCategory(c);
        }
        if (change instanceof ChangeAcceptance c) {
            return planAcceptance(c);
        }
        if (change instanceof CreateProduct c) {
            return planCreateProduct(c);
        }
        if (change instanceof UpdateProduct c) {
            return planUpdateProduct(c);
        }
        if (change instanceof MoveProduct c) {
            return planMoveProduct(c);
        }
        return planCompat((SaveCompatRules) change);
    }

    // ---------------------------------------------------------------- 大类

    private Plan planCreateCategory(CreateCategory c) {
        String code = CategoryRules.categoryCode(c.code());
        String name = CategoryRules.categoryName(c.name());
        CategoryRules.measure(c.steel(), c.measureType());
        int targetDepth = CategoryRules.targetDepth(c.targetDepth());
        if (!store.findCategoriesByCodes(List.of(code)).isEmpty() || store.findCategoryByName(name).isPresent()) {
            throw new BizException(CategoryErrorCode.CATEGORY_CONFLICT);
        }
        DimensionTemplate other = requireTemplate(DimensionTemplate.OTHER);
        int sortNo = c.sortNo() != null ? CategoryRules.sortNo(c.sortNo())
                : store.allCategories().stream().mapToInt(Category::sortNo).max().orElse(0) + SORT_STEP;
        long categoryId = idGenerator.nextId();
        Category category = new Category(categoryId, code, name, c.steel(), c.measureType(), c.accepted(),
                targetDepth, sortNo, CategoryStatus.ENABLED, 0);
        Product longTail = new Product(idGenerator.nextId(), categoryId, CategoryRules.LONG_TAIL_NAME,
                other.templateId(), null, null, null, true, CategoryRules.LONG_TAIL_DEPTH, LONG_TAIL_SORT_NO,
                CategoryStatus.ENABLED, 0);

        Plan plan = new Plan();
        plan.auditType = AUDIT_CATEGORY;
        plan.auditId = Long.toString(categoryId);
        plan.summary = "新增大类";
        plan.after = categoryValues(category);
        plan.onDuplicate = CategoryErrorCode.CATEGORY_CONFLICT;
        plan.writes = ctx -> {
            store.insertCategory(category, ctx.operatorId());
            store.insertProduct(longTail, ctx.operatorId());
        };
        plan.logs.add(new LogLine(ObjectType.CATEGORY, categoryId, name, Action.CREATE, "新增"
                + (c.steel() ? "钢材" : "非钢材") + "大类“" + name + "”（编码 " + code + "），" + measureText(c.measureType())
                + "，" + (c.accepted() ? "在受理范围内" : "不在受理范围内") + "；同时建了它的“其他品名”归口"));
        plan.events.add(new CategoryEvent.CategoryChanged(categoryId, code, Action.CREATE));
        if (c.accepted()) {
            plan.events.add(new CategoryEvent.AcceptanceChanged(List.of(code), List.of()));
        }
        plan.outcome = new Outcome(categoryId, null);
        return plan;
    }

    private Plan planUpdateCategory(UpdateCategory c) {
        Category current = requireCategory(c.categoryId());
        String name = c.name() == null ? current.name() : CategoryRules.categoryName(c.name());
        int targetDepth = c.targetDepth() == null ? current.targetDepth() : CategoryRules.targetDepth(c.targetDepth());
        int sortNo = c.sortNo() == null ? current.sortNo() : CategoryRules.sortNo(c.sortNo());
        CategoryStatus status = c.status() == null ? current.status() : c.status();
        Category next = new Category(current.categoryId(), current.code(), name, current.steel(),
                current.measureType(), current.accepted(), targetDepth, sortNo, status, current.rowVersion());
        if (next.equals(current)) {
            throw new BizException(CategoryErrorCode.NO_CHANGE);
        }
        if (!name.equals(current.name()) && store.findCategoryByName(name).isPresent()) {
            throw new BizException(CategoryErrorCode.CATEGORY_CONFLICT);
        }
        List<String> parts = new ArrayList<>();
        if (!name.equals(current.name())) {
            parts.add("名称：“" + current.name() + "” → “" + name + "”");
        }
        if (targetDepth != current.targetDepth()) {
            parts.add("目标深度：L" + current.targetDepth() + " → L" + targetDepth);
        }
        if (sortNo != current.sortNo()) {
            parts.add("排序号：" + current.sortNo() + " → " + sortNo);
        }
        Action action = Action.UPDATE;
        if (status != current.status()) {
            action = status == CategoryStatus.ENABLED ? Action.ENABLE : Action.DISABLE;
            parts.add(status == CategoryStatus.ENABLED ? "启用" : "停用");
        }

        Plan plan = new Plan();
        plan.auditType = AUDIT_CATEGORY;
        plan.auditId = Long.toString(current.categoryId());
        plan.summary = "修改大类";
        plan.before = categoryValues(current);
        plan.after = categoryValues(next);
        plan.onDuplicate = CategoryErrorCode.CATEGORY_CONFLICT;
        plan.writes = ctx -> {
            if (!store.updateCategory(next, current.rowVersion(), ctx.operatorId())) {
                throw new BizException(CategoryErrorCode.STATE_CHANGED);
            }
        };
        plan.logs.add(new LogLine(ObjectType.CATEGORY, current.categoryId(), name, action,
                current.name() + "：" + String.join("；", parts)));
        plan.events.add(new CategoryEvent.CategoryChanged(current.categoryId(), current.code(), action));
        plan.outcome = new Outcome(current.categoryId(), null);
        return plan;
    }

    private Plan planAcceptance(ChangeAcceptance c) {
        if (c.acceptedByCode().isEmpty()) {
            throw new BizException(CategoryErrorCode.NO_CHANGE);
        }
        Map<String, Boolean> wanted = new TreeMap<>(c.acceptedByCode());
        Map<String, Category> found = store.findCategoriesByCodes(wanted.keySet()).stream()
                .collect(Collectors.toMap(Category::code, x -> x));
        List<String> missing = wanted.keySet().stream().filter(code -> !found.containsKey(code)).toList();
        if (!missing.isEmpty()) {
            throw new BizException(CategoryErrorCode.CATEGORY_NOT_FOUND, "大类不存在：" + String.join("、", missing));
        }
        List<Category> changed = new ArrayList<>();
        for (Map.Entry<String, Boolean> entry : wanted.entrySet()) {
            if (entry.getValue() == null) {
                throw new BizException(CategoryErrorCode.CHANGE_INVALID,
                        CategoryErrorCode.CHANGE_INVALID.message() + "：要写明每个大类在不在受理范围内");
            }
            Category current = found.get(entry.getKey());
            if (current.accepted() != entry.getValue()) {
                changed.add(current);
            }
        }
        if (changed.isEmpty()) {
            throw new BizException(CategoryErrorCode.NO_CHANGE);
        }
        List<String> accepted = changed.stream().filter(x -> !x.accepted()).map(Category::code).toList();
        List<String> removed = changed.stream().filter(Category::accepted).map(Category::code).toList();

        Plan plan = new Plan();
        plan.auditType = AUDIT_SCOPE;
        plan.auditId = changed.size() == 1 ? changed.get(0).code() : "MULTIPLE";
        plan.summary = "调整品类受理范围";
        plan.before = AuditValues.builder().putCodes("纳入前不受理的大类", accepted).putCodes("移出前受理的大类", removed)
                .build();
        plan.after = AuditValues.builder().putCodes("纳入受理范围", accepted).putCodes("移出受理范围", removed).build();
        plan.writes = ctx -> {
            for (Category current : changed) {
                Category next = new Category(current.categoryId(), current.code(), current.name(), current.steel(),
                        current.measureType(), !current.accepted(), current.targetDepth(), current.sortNo(),
                        current.status(), current.rowVersion());
                if (!store.updateCategory(next, current.rowVersion(), ctx.operatorId())) {
                    throw new BizException(CategoryErrorCode.STATE_CHANGED);
                }
            }
        };
        for (Category current : changed) {
            boolean accept = !current.accepted();
            plan.logs.add(new LogLine(ObjectType.CATEGORY, current.categoryId(), current.name(),
                    accept ? Action.ACCEPT : Action.UNACCEPT,
                    "“" + current.name() + "”" + (accept ? "纳入受理范围" : "移出受理范围")));
        }
        plan.events.add(new CategoryEvent.AcceptanceChanged(accepted, removed));
        plan.outcome = new Outcome(changed.size() == 1 ? changed.get(0).categoryId() : null, null);
        return plan;
    }

    // ---------------------------------------------------------------- 品名

    private Plan planCreateProduct(CreateProduct c) {
        Category category = requireCategory(c.categoryId());
        if (!category.enabled()) {
            throw new BizException(CategoryErrorCode.CATEGORY_DISABLED);
        }
        String name = CategoryRules.productName(c.name());
        requireNameFree(name);
        boolean byReference = c.referenceProductId() != null;
        boolean byTemplate = c.templateCode() != null && !c.templateCode().isBlank();
        if (byReference == byTemplate) {
            throw new BizException(CategoryErrorCode.CHANGE_INVALID,
                    CategoryErrorCode.CHANGE_INVALID.message() + "：参照品名和模板编码要给一个，也只给一个");
        }
        DimensionTemplate template;
        String unitGiven = c.quantityUnit();
        String referenceName = null;
        if (byReference) {
            Product reference = store.findProduct(c.referenceProductId())
                    .filter(p -> p.categoryId() == category.categoryId())
                    .orElseThrow(() -> new BizException(CategoryErrorCode.PRODUCT_NOT_FOUND, "参照品名要是同一个大类里的品名"));
            CategoryRules.notLongTail(reference, "当参照品名");
            template = requireTemplate(reference.templateId());
            referenceName = reference.name();
            if (CategoryRules.clean(unitGiven).isEmpty()) {
                unitGiven = reference.quantityUnit();
            }
        } else {
            template = requireTemplate(c.templateCode());
        }
        CategoryRules.templateFor(template, category.measureType());
        String unit = CategoryRules.quantityUnit(category.measureType(), unitGiven);
        List<UnitConversion> conversions = CategoryRules.conversions(category.measureType(), unit, c.conversions());
        List<Product> siblings = store.productsOf(category.categoryId());
        int sortNo = siblings.stream().filter(p -> !p.longTail()).mapToInt(Product::sortNo).max().orElse(0)
                + SORT_STEP;
        long productId = idGenerator.nextId();
        Product product = new Product(productId, category.categoryId(), name, template.templateId(), unit, null,
                null, false, CategoryRules.INITIAL_DEPTH, sortNo, CategoryStatus.ENABLED, 0);
        List<Long> conversionIds = conversions.stream().map(x -> idGenerator.nextId()).toList();

        Plan plan = new Plan();
        plan.auditType = AUDIT_PRODUCT;
        plan.auditId = Long.toString(productId);
        plan.summary = "新增标准品名";
        plan.after = productValues(product, category, template, conversions);
        plan.onDuplicate = CategoryErrorCode.PRODUCT_NAME_CONFLICT;
        plan.writes = ctx -> {
            store.insertProduct(product, ctx.operatorId());
            store.replaceConversions(productId, conversions, conversionIds, ctx.operatorId());
        };
        plan.logs.add(new LogLine(ObjectType.PRODUCT, productId, name, Action.CREATE, "新增标准品名“" + name + "”，归入"
                + category.name() + "（模板 " + template.name() + "，" + measureText(category.measureType())
                + (unit == null ? "" : "，单位 " + unit) + "）"
                + (referenceName == null ? "" : "；模板和计量参照“" + referenceName + "”")));
        plan.events.add(new CategoryEvent.ProductChanged(productId, category.code(), Action.CREATE));
        plan.outcome = new Outcome(category.categoryId(), productId);
        return plan;
    }

    private Plan planUpdateProduct(UpdateProduct c) {
        Product current = requireProduct(c.productId());
        CategoryRules.notLongTail(current, "改名、改模板、改计量、提升深度、停用");
        Category category = requireCategory(current.categoryId());
        DimensionTemplate oldTemplate = requireTemplate(current.templateId());
        List<UnitConversion> oldConversions = store.conversionsOf(current.productId());

        String name = current.name();
        if (c.name() != null) {
            name = CategoryRules.productName(c.name());
            if (!name.equals(current.name())) {
                requireNameFree(name);
            }
        }
        DimensionTemplate template = oldTemplate;
        if (c.templateCode() != null) {
            template = requireTemplate(c.templateCode());
            CategoryRules.templateFor(template, category.measureType());
        }
        String unit = current.quantityUnit();
        List<UnitConversion> conversions = oldConversions;
        if (c.quantity() != null) {
            unit = CategoryRules.quantityUnit(category.measureType(), c.quantity().unit());
            conversions = CategoryRules.conversions(category.measureType(), unit, c.quantity().conversions());
        }
        Product.Dim2Type dim2Type = template.section() ? current.dim2Type() : null;
        Product.KgBasis kgBasis = template.section() ? current.kgBasis() : null;
        if (c.dim2() != null) {
            CategoryChange.Dim2 dim2 = CategoryRules.dim2(template, c.dim2());
            dim2Type = dim2.type();
            kgBasis = dim2.basis();
        }
        int depth = c.depth() == null || c.depth() == current.depth() ? current.depth()
                : CategoryRules.nextDepth(current, c.depth());
        int sortNo = c.sortNo() == null ? current.sortNo() : CategoryRules.sortNo(c.sortNo());
        CategoryStatus status = c.status() == null ? current.status() : c.status();

        Product next = new Product(current.productId(), current.categoryId(), name, template.templateId(), unit,
                dim2Type, kgBasis, false, depth, sortNo, status, current.rowVersion());
        boolean conversionsChanged = !conversions.equals(oldConversions);
        if (next.equals(current) && !conversionsChanged) {
            throw new BizException(CategoryErrorCode.NO_CHANGE);
        }
        List<String> parts = new ArrayList<>();
        if (!name.equals(current.name())) {
            parts.add("名称：“" + current.name() + "” → “" + name + "”");
        }
        if (template.templateId() != oldTemplate.templateId()) {
            parts.add("模板：" + oldTemplate.name() + " → " + template.name() + "（生效以后的数据按新模板，之前的不重算）");
        }
        if (!Objects.equals(unit, current.quantityUnit())) {
            parts.add("标准数量单位：" + current.quantityUnit() + " → " + unit);
        }
        if (conversionsChanged) {
            parts.add("可换算的上传单位改为 " + conversionText(conversions, unit));
        }
        if (dim2Type != current.dim2Type() || kgBasis != current.kgBasis()) {
            parts.add("第二维度：" + dim2Text(current.dim2Type(), current.kgBasis()) + " → " + dim2Text(dim2Type, kgBasis)
                    + (dim2Type != null ? "（历史数据不按新类型重算）" : ""));
        }
        if (depth != current.depth()) {
            parts.add("标准化深度：L" + current.depth() + " → L" + depth);
        }
        if (sortNo != current.sortNo()) {
            parts.add("排序号：" + current.sortNo() + " → " + sortNo);
        }
        Action action = Action.UPDATE;
        if (status != current.status()) {
            action = status == CategoryStatus.ENABLED ? Action.ENABLE : Action.DISABLE;
            parts.add(status == CategoryStatus.ENABLED ? "启用" : "停用");
        }
        List<UnitConversion> newConversions = conversions;
        List<Long> conversionIds = conversionsChanged
                ? conversions.stream().map(x -> idGenerator.nextId()).toList() : List.of();
        DimensionTemplate newTemplate = template;

        Plan plan = new Plan();
        plan.auditType = AUDIT_PRODUCT;
        plan.auditId = Long.toString(current.productId());
        plan.summary = "修改标准品名";
        plan.before = productValues(current, category, oldTemplate, oldConversions);
        plan.after = productValues(next, category, newTemplate, newConversions);
        plan.onDuplicate = CategoryErrorCode.PRODUCT_NAME_CONFLICT;
        plan.writes = ctx -> {
            if (!store.updateProduct(next, current.rowVersion(), ctx.operatorId())) {
                throw new BizException(CategoryErrorCode.STATE_CHANGED);
            }
            if (conversionsChanged) {
                store.replaceConversions(current.productId(), newConversions, conversionIds, ctx.operatorId());
            }
        };
        plan.logs.add(new LogLine(ObjectType.PRODUCT, current.productId(), name, action,
                category.name() + " › " + current.name() + "：" + String.join("；", parts)));
        plan.events.add(new CategoryEvent.ProductChanged(current.productId(), category.code(), action));
        plan.outcome = new Outcome(category.categoryId(), current.productId());
        return plan;
    }

    private Plan planMoveProduct(MoveProduct c) {
        Product current = requireProduct(c.productId());
        Category from = requireCategory(current.categoryId());
        Category to = requireCategory(c.targetCategoryId());
        CategoryRules.movable(current, from, to);
        int sortNo = store.productsOf(to.categoryId()).stream().filter(p -> !p.longTail()).mapToInt(Product::sortNo)
                .max().orElse(0) + SORT_STEP;
        Product next = new Product(current.productId(), to.categoryId(), current.name(), current.templateId(),
                current.quantityUnit(), current.dim2Type(), current.kgBasis(), false, current.depth(), sortNo,
                current.status(), current.rowVersion());

        Plan plan = new Plan();
        plan.auditType = AUDIT_PRODUCT;
        plan.auditId = Long.toString(current.productId());
        plan.summary = "品名移到别的大类";
        plan.before = AuditValues.builder().platformParam("品名", current.name()).platformParam("所属大类", from.code())
                .build();
        plan.after = AuditValues.builder().platformParam("品名", current.name()).platformParam("所属大类", to.code())
                .build();
        plan.writes = ctx -> {
            if (!store.updateProduct(next, current.rowVersion(), ctx.operatorId())) {
                throw new BizException(CategoryErrorCode.STATE_CHANGED);
            }
        };
        plan.logs.add(new LogLine(ObjectType.PRODUCT, current.productId(), current.name(), Action.MOVE,
                "“" + current.name() + "”从" + from.name() + "移到" + to.name()));
        plan.events.add(new CategoryEvent.ProductMoved(current.productId(), from.code(), to.code()));
        plan.outcome = new Outcome(to.categoryId(), current.productId());
        return plan;
    }

    private Plan planCompat(SaveCompatRules c) {
        Product current = requireProduct(c.productId());
        CategoryRules.notLongTail(current, "配兼容性规则");
        Category category = requireCategory(current.categoryId());
        List<CompatSpec> wanted = CategoryRules.compatRules(c.rules());
        Set<String> unknown = materials.unknown(wanted.stream().map(CompatSpec::materialCode).distinct().toList());
        if (!unknown.isEmpty()) {
            throw new BizException(CategoryErrorCode.COMPAT_RULE_INVALID,
                    "材质字典里没有这些牌号：" + unknown.stream().sorted().collect(Collectors.joining("、")));
        }
        List<CompatSpec> existing = store.compatRulesOf(current.productId()).stream()
                .map(r -> new CompatSpec(r.materialCode(), r.verdict(), r.specRange(), r.handling())).toList();
        if (existing.equals(wanted)) {
            throw new BizException(CategoryErrorCode.NO_CHANGE);
        }
        List<CompatRule> rows = wanted.stream().map(s -> new CompatRule(idGenerator.nextId(), current.productId(),
                s.materialCode(), s.verdict(), s.specRange(), s.handling())).toList();

        Plan plan = new Plan();
        plan.auditType = AUDIT_PRODUCT;
        plan.auditId = Long.toString(current.productId());
        plan.summary = "保存品名与材质的兼容性规则";
        plan.before = compatValues(current, existing);
        plan.after = compatValues(current, wanted);
        plan.writes = ctx -> {
            if (!store.touchProduct(current.productId(), current.rowVersion(), ctx.operatorId())) {
                throw new BizException(CategoryErrorCode.STATE_CHANGED);
            }
            store.replaceCompatRules(current.productId(), rows, ctx.operatorId());
        };
        plan.logs.add(new LogLine(ObjectType.PRODUCT, current.productId(), current.name(), Action.COMPAT,
                category.name() + " › " + current.name() + "：兼容性规则由 " + existing.size() + " 条改为 " + wanted.size()
                        + " 条（合法组合 " + count(wanted, CompatRule.Verdict.LEGAL) + " 条，不合法组合 "
                        + count(wanted, CompatRule.Verdict.ILLEGAL) + " 条）"));
        plan.events.add(new CategoryEvent.ProductChanged(current.productId(), category.code(), Action.COMPAT));
        plan.outcome = new Outcome(category.categoryId(), current.productId());
        return plan;
    }

    // ---------------------------------------------------------------- 公共

    private Category requireCategory(long categoryId) {
        return store.findCategory(categoryId).orElseThrow(() -> new BizException(CategoryErrorCode.CATEGORY_NOT_FOUND));
    }

    private Product requireProduct(long productId) {
        return store.findProduct(productId).orElseThrow(() -> new BizException(CategoryErrorCode.PRODUCT_NOT_FOUND));
    }

    private DimensionTemplate requireTemplate(String code) {
        return store.templates().stream().filter(x -> x.code().equals(code)).findFirst()
                .orElseThrow(() -> new BizException(CategoryErrorCode.TEMPLATE_NOT_USABLE, "没有这个统计维度模板"));
    }

    private DimensionTemplate requireTemplate(long templateId) {
        return store.templates().stream().filter(x -> x.templateId() == templateId).findFirst()
                .orElseThrow(() -> new IllegalStateException("品名指到的统计维度模板 " + templateId + " 不存在"));
    }

    /** 标准品名在全平台不重名，停用的也占着名字。 */
    private void requireNameFree(String name) {
        if (store.findProductByNameKey(name).isPresent()) {
            throw new BizException(CategoryErrorCode.PRODUCT_NAME_CONFLICT);
        }
    }

    private static AuditValues categoryValues(Category c) {
        return AuditValues.builder().platformParam("编码", c.code()).platformParam("名称", c.name())
                .platformParam("是不是钢材", c.steel() ? "是" : "否").platformParam("计量类型", c.measureType().name())
                .platformParam("在不在受理范围内", c.accepted() ? "是" : "否")
                .platformParam("目标深度", Integer.toString(c.targetDepth()))
                .platformParam("排序号", Integer.toString(c.sortNo())).platformParam("状态", c.status().name()).build();
    }

    private static AuditValues productValues(Product p, Category category, DimensionTemplate template,
            List<UnitConversion> conversions) {
        return AuditValues.builder().platformParam("名称", p.name()).platformParam("所属大类", category.code())
                .platformParam("模板", template.code()).platformParam("计量类型", category.measureType().name())
                .platformParam("标准数量单位", p.quantityUnit())
                .platformParam("可换算的上传单位", conversions.isEmpty() ? null : conversionText(conversions, p.quantityUnit()))
                .platformParam("第二维度", p.dim2Type() == null ? null : p.dim2Type().name())
                .platformParam("公斤数口径", p.kgBasis() == null ? null : p.kgBasis().name())
                .platformParam("标准化深度", Integer.toString(p.depth()))
                .platformParam("排序号", Integer.toString(p.sortNo())).platformParam("状态", p.status().name()).build();
    }

    private static AuditValues compatValues(Product p, List<CompatSpec> rules) {
        return AuditValues.builder().platformParam("品名", p.name())
                .platformParam("规则条数", Integer.toString(rules.size()))
                .platformParam("合法的牌号", materials(rules, CompatRule.Verdict.LEGAL))
                .platformParam("不合法的牌号", materials(rules, CompatRule.Verdict.ILLEGAL)).build();
    }

    private static String materials(List<CompatSpec> rules, CompatRule.Verdict verdict) {
        String joined = rules.stream().filter(r -> r.verdict() == verdict).map(CompatSpec::materialCode)
                .collect(Collectors.joining(","));
        return joined.isEmpty() ? null : joined;
    }

    private static long count(List<CompatSpec> rules, CompatRule.Verdict verdict) {
        return rules.stream().filter(r -> r.verdict() == verdict).count();
    }

    private static String measureText(MeasureType type) {
        return type == MeasureType.TONNAGE ? "按吨位" : "按数量";
    }

    private static String conversionText(List<UnitConversion> conversions, String unit) {
        if (conversions.isEmpty()) {
            return "无";
        }
        return conversions.stream().map(c -> c.uploadUnit() + "=" + c.factor().toPlainString() + unit)
                .collect(Collectors.joining("、"));
    }

    private static String dim2Text(Product.Dim2Type type, Product.KgBasis basis) {
        if (type == null) {
            return "没有配置";
        }
        if (type == Product.Dim2Type.NEG_TOLERANCE) {
            return "负差段";
        }
        return "公斤段（" + (basis == Product.KgBasis.PER_PIECE ? "单支重量" : "每米重量") + "）";
    }
}
