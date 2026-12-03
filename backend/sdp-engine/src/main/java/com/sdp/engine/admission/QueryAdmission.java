package com.sdp.engine.admission;

import com.sdp.common.error.BizException;
import com.sdp.common.error.CommonErrorCode;
import com.sdp.common.params.ParamReader;
import com.sdp.common.params.ParamSnapshot;
import com.sdp.common.params.disclosure.DisclosureGranularity;
import com.sdp.common.params.disclosure.DisclosureGranularityReader;
import com.sdp.common.params.disclosure.DisclosureGranularitySnapshot;
import com.sdp.disclosure.DisclosureKernel;
import com.sdp.disclosure.DisclosureParams;
import com.sdp.disclosure.PoolVerdict;
import com.sdp.disclosure.rollup.RollupParams;
import com.sdp.engine.admission.rule.QueryRules;
import com.sdp.engine.admission.rule.ScopedRule;
import com.sdp.engine.admission.rule.ShapeContext;
import com.sdp.engine.admission.rule.ShapeRule;
import com.sdp.engine.admission.rule.WholePeriods;
import com.sdp.masterdata.category.CategoryDirectory;
import com.sdp.masterdata.category.DimensionTemplate;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 查询准入：所有出数的路径共用的<b>一处</b>校验和取数范围。看板、多维查询、量价视图、导出、查询方案、定时发送、
 * 拉取接口在读事实数据以前都先调 {@link #admit}；出口不同，规则一条都不变。
 *
 * <p>做的是 PRD 08 第 1.1 节判定顺序里的三步：
 * <ol>
 *   <li>第 2 步 查询形态：不合要求的拒绝并说明（错误码 2003“参数不合法”，不新增错误码）</li>
 *   <li>第 4 步 可见范围：取自资格登记，不取自请求。请求里点名了范围以外的大类或品名，返回“无此品类”
 *       （错误码 3101），和这个大类、品名根本不存在时一模一样，并且记一笔范围外请求</li>
 *   <li>第 5 步 品类有效池：各大类按日期判断够不够 N_min，不足的日期这个大类不返回数据</li>
 * </ol>
 * 第 1 步（登录、资格和订阅有效）、第 3 步（数据池够不够 N_min）不在这里，由调用的一方在前面做；
 * 第 6 步以后是引擎后面的事。
 *
 * <p>先后：先做只看形态的规则（不读任何数据），再定可见范围，然后才对着大类的披露粒度判断。
 * 这样对范围以外的大类，调用方看不出它的配置，也看不出它存不存在。
 */
public class QueryAdmission {

    /** 业务日期按东八区算。 */
    public static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");

    /** “无此品类”：大类或品名不存在，或者不在可见范围里，都是这一句。 */
    public static final String NO_SUCH_CATEGORY = "无此品类";

    private static final Logger log = LoggerFactory.getLogger(QueryAdmission.class);

    /** 选了多于这么多个品名时，一次读整棵品类树，不再一个个查。 */
    private static final int PRODUCT_LOOKUP_ONE_BY_ONE = 3;

    private final VisibleScopeSource scopes;
    private final CategoryPoolSource pools;
    private final OutOfScopeRequestSink outOfScope;
    private final CategoryDirectory categories;
    private final DisclosureGranularityReader granularities;
    private final ParamReader params;
    private final Clock clock;

    public QueryAdmission(VisibleScopeSource scopes, CategoryPoolSource pools, OutOfScopeRequestSink outOfScope,
                          CategoryDirectory categories, DisclosureGranularityReader granularities,
                          ParamReader params, Clock clock) {
        this.scopes = Objects.requireNonNull(scopes, "scopes");
        this.pools = Objects.requireNonNull(pools, "pools");
        this.outOfScope = Objects.requireNonNull(outOfScope, "outOfScope");
        this.categories = Objects.requireNonNull(categories, "categories");
        this.granularities = Objects.requireNonNull(granularities, "granularities");
        this.params = Objects.requireNonNull(params, "params");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /**
     * 校验一次查询，定下取数范围。
     *
     * @param subject 发起查询的主体，取自登录态
     * @param request 调用方原样交来的查询形态
     * @return 过了准入的查询
     * @throws QueryRejectedException 查询形态不合要求（2003）
     * @throws BizException           点名了不存在或者范围以外的大类、品名（3101“无此品类”）；
     *                                这个主体一个大类都看不到（1102）；参数或披露粒度读不到（5820，不用默认值顶替）
     */
    public AdmittedQuery admit(QuerySubject subject, QueryShapeRequest request) {
        Objects.requireNonNull(subject, "subject");

        // 第 2 步里只看形态就能判断的部分
        QueryShape shape = QueryShapeParser.parse(request);
        for (ShapeRule rule : QueryRules.SHAPE) {
            rule.check(shape);
        }

        // 第 4 步：可见范围
        Scope scope = resolveScope(subject, shape);

        // 第 2 步里要对着大类的配置判断的部分
        DisclosureGranularitySnapshot granularitySnapshot = granularities.snapshot();
        Map<String, DisclosureGranularity> granularityByCategory = new LinkedHashMap<>();
        List<ShapeContext.CategoryContext> categoryContexts = new ArrayList<>();
        for (String code : scope.categories) {
            DisclosureGranularity granularity = granularitySnapshot.effective(code);
            granularityByCategory.put(code, granularity);
            categoryContexts.add(new ShapeContext.CategoryContext(code, granularity));
        }
        ShapeContext context = new ShapeContext(LocalDate.now(clock.withZone(ZONE)), categoryContexts,
                scope.singleProduct);
        for (ScopedRule rule : QueryRules.SCOPED) {
            rule.check(shape, context);
        }

        ParamSnapshot paramSnapshot = params.snapshot();
        DisclosureParams disclosureParams = AdmissionParams.disclosure(paramSnapshot);
        RollupParams rollupParams = AdmissionParams.rollup(paramSnapshot);

        // 第 5 步：品类有效池，每个资格大类各判一次
        DateSpan span = new DateSpan(shape.from(), shape.to());
        Map<String, CategoryAvailability> availability = new LinkedHashMap<>();
        for (String code : scope.categories) {
            availability.put(code, judgePools(subject, code, span, disclosureParams));
        }

        List<DateSpan> judgementPeriods = List.of();
        if (shape.usesSubProduct()) {
            String code = scope.singleProduct.categoryCode();
            judgementPeriods = WholePeriods.split(shape.from(), shape.to(),
                    QueryTimeGrain.of(granularityByCategory.get(code).wholePeriod()));
        }
        return new AdmittedQuery(subject, shape, scope.visible, scope.categories, scope.products,
                granularityByCategory, availability, disclosureParams, rollupParams, paramSnapshot.revision(),
                granularitySnapshot.revision(), judgementPeriods);
    }

    private Scope resolveScope(QuerySubject subject, QueryShape shape) {
        Set<String> granted = scopes.visibleCategoryCodes(subject);
        Map<String, CategoryDirectory.CategoryFacts> existing = granted == null || granted.isEmpty() ? Map.of()
                : categories.lookup(granted);
        Set<String> visible = new TreeSet<>(existing.keySet());

        List<String> wantedCategories = shape.members(QueryDim.CATEGORY);
        List<String> wantedProducts = shape.members(QueryDim.PRODUCT);

        // 点名的大类：不存在和范围以外是同一个结果
        boolean missing = false;
        if (!wantedCategories.isEmpty()) {
            Set<String> outside = wantedCategories.stream().filter(code -> !visible.contains(code))
                    .collect(Collectors.toCollection(TreeSet::new));
            if (!outside.isEmpty()) {
                missing = true;
                categories.lookup(outside).keySet().forEach(code -> recordOutOfScope(subject, shape, code));
            }
        }

        // 点名的品名：写法不对、不存在、所在大类在范围以外，也是同一个结果
        Map<Long, CategoryDirectory.ProductInfo> products = new TreeMap<>();
        if (!wantedProducts.isEmpty()) {
            Map<Long, CategoryDirectory.ProductInfo> found = lookupProducts(wantedProducts);
            Set<String> outside = new TreeSet<>();
            for (String raw : wantedProducts) {
                Long id = parseId(raw);
                CategoryDirectory.ProductInfo info = id == null ? null : found.get(id);
                if (info == null) {
                    missing = true;
                } else if (!visible.contains(info.category().code())) {
                    missing = true;
                    outside.add(info.category().code());
                } else {
                    products.put(id, info);
                }
            }
            outside.forEach(code -> recordOutOfScope(subject, shape, code));
        }
        if (missing) {
            throw new BizException(CommonErrorCode.RESOURCE_NOT_FOUND, NO_SUCH_CATEGORY);
        }
        if (visible.isEmpty()) {
            // 没有有效资格的主体本来到不了这里（第 1 步由调用的一方拦）；到了也不给任何东西
            throw new BizException(CommonErrorCode.FORBIDDEN);
        }

        Set<String> involved;
        if (!products.isEmpty()) {
            involved = products.values().stream().map(info -> info.category().code())
                    .collect(Collectors.toCollection(TreeSet::new));
            if (!wantedCategories.isEmpty() && !wantedCategories.containsAll(involved)) {
                throw new QueryRejectedException(QueryRejectReason.PRODUCT_OUTSIDE_SELECTED_CATEGORY);
            }
        } else if (!wantedCategories.isEmpty()) {
            involved = new TreeSet<>(wantedCategories);
        } else {
            involved = visible;
        }

        ShapeContext.ProductContext single = null;
        if (products.size() == 1) {
            CategoryDirectory.ProductInfo info = products.values().iterator().next();
            single = new ShapeContext.ProductContext(info.product().productId(), info.category().code(),
                    info.product().depth(), info.product().longTail(),
                    info.template().dims().stream().map(DimensionTemplate.Dim::dimCode).collect(Collectors.toSet()));
        }
        return new Scope(visible, List.copyOf(involved), List.copyOf(products.keySet()), single);
    }

    private Map<Long, CategoryDirectory.ProductInfo> lookupProducts(List<String> rawIds) {
        Set<Long> ids = new TreeSet<>();
        for (String raw : rawIds) {
            Long id = parseId(raw);
            if (id != null) {
                ids.add(id);
            }
        }
        Map<Long, CategoryDirectory.ProductInfo> found = new TreeMap<>();
        if (ids.isEmpty()) {
            return found;
        }
        if (ids.size() <= PRODUCT_LOOKUP_ONE_BY_ONE) {
            for (Long id : ids) {
                categories.product(id).ifPresent(info -> found.put(id, info));
            }
            return found;
        }
        for (CategoryDirectory.CategoryNode node : categories.tree().categories()) {
            for (CategoryDirectory.ProductNode product : node.products()) {
                long id = product.product().productId();
                if (ids.contains(id)) {
                    found.put(id, new CategoryDirectory.ProductInfo(product.product(), node.category(),
                            product.template()));
                }
            }
        }
        return found;
    }

    private static Long parseId(String raw) {
        if (raw == null || raw.length() > 19 || !raw.chars().allMatch(c -> c >= '0' && c <= '9')) {
            return null;
        }
        try {
            long id = Long.parseLong(raw);
            return id > 0 ? id : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private void recordOutOfScope(QuerySubject subject, QueryShape shape, String categoryCode) {
        try {
            outOfScope.record(subject, shape.exit(), categoryCode);
        } catch (RuntimeException e) {
            // 记不上不影响拒绝；不能因为记数的地方出了问题，就让范围以外的请求换一种表现
            log.error("范围外请求没有记上 enterpriseId={} exit={} categoryCode={}", subject.enterpriseId(),
                    shape.exit(), categoryCode, e);
        }
    }

    private CategoryAvailability judgePools(QuerySubject subject, String categoryCode, DateSpan span,
                                            DisclosureParams disclosureParams) {
        List<CategoryPoolSource.PoolCount> counts = pools.effectivePools(subject, categoryCode, span);
        List<CategoryPoolSource.PoolCount> sorted = counts == null ? List.of() : counts.stream()
                .sorted(Comparator.comparing(count -> count.span().from())).toList();

        List<CategoryAvailability.Segment> segments = new ArrayList<>();
        LocalDate cursor = span.from();
        for (CategoryPoolSource.PoolCount count : sorted) {
            DateSpan part = count.span();
            if (part.from().isBefore(cursor) || part.to().isAfter(span.to())) {
                // 来源给的日期段互相重叠，或者超出了所问的范围：哪个数对不知道，整个大类按不知道处理
                log.error("品类有效池的来源给出的日期段不合要求 categoryCode={}", categoryCode);
                return new CategoryAvailability(categoryCode,
                        List.of(new CategoryAvailability.Segment(span, false, null)));
            }
            if (part.from().isAfter(cursor)) {
                segments.add(new CategoryAvailability.Segment(new DateSpan(cursor, part.from().minusDays(1)), false,
                        null));
            }
            PoolVerdict verdict = DisclosureKernel.judgePool(count.enterprises(), disclosureParams);
            segments.add(new CategoryAvailability.Segment(part, verdict.sufficient(), verdict.shortfall()));
            cursor = part.to().plusDays(1);
        }
        if (!cursor.isAfter(span.to())) {
            segments.add(new CategoryAvailability.Segment(new DateSpan(cursor, span.to()), false, null));
        }
        return new CategoryAvailability(categoryCode, segments);
    }

    /** 定下来的范围。 */
    private record Scope(Set<String> visible, List<String> categories, List<Long> products,
                         ShapeContext.ProductContext singleProduct) {
    }
}
