package com.sdp.enterprise;

import com.sdp.common.paging.KeysetCursor;
import com.sdp.common.paging.KeysetPage;
import com.sdp.enterprise.persistence.biz.JdbcEnterpriseStore;
import com.sdp.enterprise.persistence.biz.JdbcSectorStatusStore;
import com.sdp.enterprise.status.DownstreamStatus;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 下游企业的列表和单家查询。这里不检查权限：调用的一方负责只让可以看的人看（运营后台的入口在
 * {@link com.sdp.enterprise.admin.EnterpriseAdminQueries}）。上游任何情况下都不能看到单家下游企业，不要把这里的结果给上游。
 *
 * <p>列表的取法是“先按顺序取一批候选，再按主键批量取另一张表补齐、筛掉不符合的”，每一条 SQL 都只在一张表上走主键或索引，
 * 不做跨表关联，执行计划不随数据分布变。三种情况：
 * <ul>
 *   <li>没有关键字：从板块状态表按企业标识从大到小取（筛状态时走状态索引），再取档案，入驻来源在取回来以后筛；</li>
 *   <li>关键字是名称：从企业档案的名称索引按前缀取，按（名称，企业标识）从小到大，再取状态，没有下游身份的、
 *       状态或来源不符合的在取回来以后筛掉；</li>
 *   <li>关键字全是数字：按企业标识点查。</li>
 * </ul>
 *
 * <p>取回来以后再筛，就可能翻了很多候选还凑不满一页。一次请求最多看 {@link #MAX_SCAN} 个候选，到了就先返回：
 * 所以<b>一页可能不满，甚至是空的，只要 nextCursor 不为空就还有下一页</b>。
 */
public class EnterpriseQueries {

    /** 一页最多多少家。 */
    public static final int MAX_PAGE_SIZE = 100;

    /** 走一遍全部下游企业时一批最多多少家。 */
    public static final int MAX_WALK_BATCH = 500;
    /** 一次请求最多看多少个候选。 */
    static final int MAX_SCAN = 2000;

    /** 取回来还要筛的时候，一批取多少个候选。 */
    static final int BATCH = 200;

    private final JdbcEnterpriseStore enterprises;
    private final JdbcSectorStatusStore statuses;

    public EnterpriseQueries(JdbcEnterpriseStore enterprises, JdbcSectorStatusStore statuses) {
        this.enterprises = enterprises;
        this.statuses = statuses;
    }

    /** 一家下游企业。没有档案或者没有下游身份的为空。 */
    public Optional<DownstreamEnterprise> findDownstream(long enterpriseId) {
        Optional<DownstreamStatus> status = statuses.find(enterpriseId);
        if (status.isEmpty()) {
            return Optional.empty();
        }
        return enterprises.find(enterpriseId).map(profile -> new DownstreamEnterprise(profile, status.get()));
    }

    /**
     * 按企业标识从大到小，取标识比 beforeId 小的一批下游企业的板块状态（各种状态都在内，包括已退出）。
     * 给要把全部下游企业走一遍的后台任务用（例如通知全部下游企业）：第一批传 {@link Long#MAX_VALUE}，
     * 下一批传上一批最后一家的标识，取回来不满 limit 家就是走完了。只读板块状态一张表，顺着主键取。
     *
     * @param limit 1 到 {@link #MAX_WALK_BATCH}
     */
    public List<DownstreamStatus> downstreamStatusesBefore(long beforeId, int limit) {
        if (limit < 1 || limit > MAX_WALK_BATCH) {
            throw new IllegalArgumentException("一批 1 到 " + MAX_WALK_BATCH + " 家");
        }
        return statuses.pageBefore(null, beforeId, limit);
    }

    /**
     * 下游企业列表的一页。
     *
     * @param cursor   上一页返回的 nextCursor；第一页传 null。换了筛选条件要从第一页重新取
     * @param pageSize 1 到 {@link #MAX_PAGE_SIZE}
     */
    public KeysetPage<DownstreamEnterprise> pageDownstream(DownstreamEnterpriseFilter filter, String cursor,
            int pageSize) {
        if (pageSize < 1 || pageSize > MAX_PAGE_SIZE) {
            throw new IllegalArgumentException("一页 1 到 " + MAX_PAGE_SIZE + " 家");
        }
        boolean first = cursor == null || cursor.isBlank();
        if (filter.keywordIsEnterpriseId()) {
            // 点查最多一家，没有下一页；带着游标来的按没有了算
            List<DownstreamEnterprise> found = first
                    ? findDownstream(Long.parseLong(filter.keyword())).filter(filter::matches).stream().toList()
                    : List.of();
            return new KeysetPage<>(found, null);
        }
        if (filter.keyword() != null) {
            return pageByName(filter, first ? null : KeysetCursor.decode(cursor, String.class, Long.class), pageSize);
        }
        return pageById(filter, first ? Long.MAX_VALUE : (Long) KeysetCursor.decode(cursor, Long.class).get(0),
                pageSize);
    }

    private KeysetPage<DownstreamEnterprise> pageById(DownstreamEnterpriseFilter filter, long beforeId, int pageSize) {
        // 不用在取回来以后筛的时候，候选就是结果，取一页多一家就够了
        int batch = filter.source() == null ? pageSize + 1 : BATCH;
        List<DownstreamEnterprise> matched = new ArrayList<>();
        long position = beforeId;
        int scanned = 0;
        boolean exhausted = false;
        while (matched.size() <= pageSize && scanned < MAX_SCAN && !exhausted) {
            List<DownstreamStatus> candidates = statuses.pageBefore(filter.status(), position, batch);
            exhausted = candidates.size() < batch;
            if (candidates.isEmpty()) {
                break;
            }
            Map<Long, EnterpriseProfile> profiles = enterprises
                    .findByIds(candidates.stream().map(DownstreamStatus::enterpriseId).toList()).stream()
                    .collect(Collectors.toMap(EnterpriseProfile::enterpriseId, Function.identity()));
            for (DownstreamStatus candidate : candidates) {
                EnterpriseProfile profile = profiles.get(candidate.enterpriseId());
                if (profile != null && (filter.source() == null || profile.source() == filter.source())) {
                    matched.add(new DownstreamEnterprise(profile, candidate));
                }
            }
            scanned += candidates.size();
            position = candidates.get(candidates.size() - 1).enterpriseId();
        }
        if (matched.size() > pageSize) {
            List<DownstreamEnterprise> items = List.copyOf(matched.subList(0, pageSize));
            return new KeysetPage<>(items, KeysetCursor.encode(List.of(items.get(pageSize - 1).enterpriseId())));
        }
        return new KeysetPage<>(matched, exhausted ? null : KeysetCursor.encode(List.of(position)));
    }

    private KeysetPage<DownstreamEnterprise> pageByName(DownstreamEnterpriseFilter filter, List<Object> after,
            int pageSize) {
        List<DownstreamEnterprise> matched = new ArrayList<>();
        String afterName = after == null ? null : (String) after.get(0);
        long afterId = after == null ? 0 : (Long) after.get(1);
        int scanned = 0;
        boolean exhausted = false;
        while (matched.size() <= pageSize && scanned < MAX_SCAN && !exhausted) {
            List<EnterpriseProfile> candidates = enterprises.pageByNamePrefix(filter.keyword(), afterName, afterId,
                    BATCH);
            exhausted = candidates.size() < BATCH;
            if (candidates.isEmpty()) {
                break;
            }
            List<Long> downstreamIds = candidates.stream().filter(EnterpriseProfile::downstream)
                    .map(EnterpriseProfile::enterpriseId).toList();
            Map<Long, DownstreamStatus> found = statuses.findByIds(downstreamIds).stream()
                    .collect(Collectors.toMap(DownstreamStatus::enterpriseId, Function.identity()));
            for (EnterpriseProfile candidate : candidates) {
                DownstreamStatus status = found.get(candidate.enterpriseId());
                if (status != null) {
                    DownstreamEnterprise enterprise = new DownstreamEnterprise(candidate, status);
                    if (filter.matches(enterprise)) {
                        matched.add(enterprise);
                    }
                }
            }
            scanned += candidates.size();
            EnterpriseProfile last = candidates.get(candidates.size() - 1);
            afterName = last.name();
            afterId = last.enterpriseId();
        }
        if (matched.size() > pageSize) {
            List<DownstreamEnterprise> items = List.copyOf(matched.subList(0, pageSize));
            EnterpriseProfile last = items.get(pageSize - 1).profile();
            return new KeysetPage<>(items, KeysetCursor.encode(List.of(last.name(), last.enterpriseId())));
        }
        return new KeysetPage<>(matched, exhausted ? null : KeysetCursor.encode(List.of(afterName, afterId)));
    }
}
