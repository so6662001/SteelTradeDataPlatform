package com.sdp.engine.admission;

import com.sdp.common.params.disclosure.DisclosureGranularity;
import com.sdp.disclosure.DisclosureParams;
import com.sdp.disclosure.rollup.RollupParams;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;

/**
 * 过了准入的一次查询：形态合要求，取数范围已经由服务端定好。出数的路径拿着它往下做，
 * 不再回头看请求里的东西。
 *
 * <p>只有 {@link QueryAdmission} 造得出来（构造器包内可见）：没有过准入就拿不到它。
 *
 * <p>往下做的时候：
 * <ul>
 *   <li>只读 {@link #categories()} 里的大类、{@link #products()} 里的品名（为空表示这些大类下的全部品名）；
 *       范围以外的大类不进任何合计、小计、占比的分母、排名（PV-118）</li>
 *   <li>每个大类只在 {@link #availability} 说能出数的日期出数；跨大类的合计按日期只含当日能出数的大类（PV-119）</li>
 *   <li>门槛用 {@link #disclosureParams()}、{@link #rollupParams()}，一次查询从头到尾用这一份</li>
 *   <li>{@link #revisionKey()} 记进查询审计和缓存键</li>
 *   <li>品名以下的查询按 {@link #judgementPeriods()} 逐个周期判定（PRD 08 第 1.1 节第 11 步）</li>
 * </ul>
 */
public final class AdmittedQuery {

    private final QuerySubject subject;
    private final QueryShape shape;
    private final Set<String> visibleCategories;
    private final List<String> categories;
    private final List<Long> products;
    private final Map<String, DisclosureGranularity> granularities;
    private final Map<String, CategoryAvailability> availability;
    private final DisclosureParams disclosureParams;
    private final RollupParams rollupParams;
    private final int paramRevision;
    private final int granularityRevision;
    private final List<DateSpan> judgementPeriods;

    AdmittedQuery(QuerySubject subject, QueryShape shape, Set<String> visibleCategories, List<String> categories,
                  List<Long> products, Map<String, DisclosureGranularity> granularities,
                  Map<String, CategoryAvailability> availability, DisclosureParams disclosureParams,
                  RollupParams rollupParams, int paramRevision, int granularityRevision,
                  List<DateSpan> judgementPeriods) {
        this.subject = subject;
        this.shape = shape;
        this.visibleCategories = Collections.unmodifiableSet(new TreeSet<>(visibleCategories));
        this.categories = List.copyOf(categories);
        this.products = List.copyOf(products);
        this.granularities = Collections.unmodifiableMap(new LinkedHashMap<>(granularities));
        this.availability = Collections.unmodifiableMap(new LinkedHashMap<>(availability));
        this.disclosureParams = disclosureParams;
        this.rollupParams = rollupParams;
        this.paramRevision = paramRevision;
        this.granularityRevision = granularityRevision;
        this.judgementPeriods = List.copyOf(judgementPeriods);
    }

    public QuerySubject subject() {
        return subject;
    }

    /** 查询形态。 */
    public QueryShape shape() {
        return shape;
    }

    /** 这个主体现在的可见范围（存在的大类），按编码。取自资格登记，不取自请求。 */
    public Set<String> visibleCategories() {
        return visibleCategories;
    }

    /** 这次查询涉及的大类，按编码：请求里选了的就是选的那些，没有选的是可见范围里的全部。都在可见范围里。 */
    public List<String> categories() {
        return categories;
    }

    /** 请求里选定的品名，按标识；没有选品名时是空的，表示 {@link #categories()} 下的全部品名。 */
    public List<Long> products() {
        return products;
    }

    /** 选定的那一个品名；品名以下的查询一定有。 */
    public Optional<Long> singleProduct() {
        return products.size() == 1 ? Optional.of(products.get(0)) : Optional.empty();
    }

    /** 涉及的各大类实际执行的披露粒度，校验时用的就是这一份。 */
    public Map<String, DisclosureGranularity> granularities() {
        return granularities;
    }

    /** 涉及的各大类在各日期能不能出数。 */
    public Map<String, CategoryAvailability> availability() {
        return availability;
    }

    /** 一个大类在各日期能不能出数；不在这次查询涉及的大类里时抛异常。 */
    public CategoryAvailability availability(String categoryCode) {
        CategoryAvailability found = availability.get(categoryCode);
        if (found == null) {
            throw new IllegalArgumentException("这次查询不涉及这个大类");
        }
        return found;
    }

    /** 披露门槛，取自参数中心。 */
    public DisclosureParams disclosureParams() {
        return disclosureParams;
    }

    /** 合并上卷的门槛：披露门槛加“上卷保留成员数”，都取自参数中心。 */
    public RollupParams rollupParams() {
        return rollupParams;
    }

    /** 平台参数的修订号。 */
    public int paramRevision() {
        return paramRevision;
    }

    /** 分品类披露粒度的修订号。 */
    public int granularityRevision() {
        return granularityRevision;
    }

    /** 两个修订号拼成的一个键，记进查询审计和缓存键：任何一个参数或者任何一个大类的披露粒度有新版本生效，它就变。 */
    public String revisionKey() {
        return "p" + paramRevision + "g" + granularityRevision;
    }

    /**
     * 品名以下的查询要逐个判定的整周期，从早到晚；不是品名以下的查询时是空的。
     */
    public List<DateSpan> judgementPeriods() {
        return judgementPeriods;
    }
}
