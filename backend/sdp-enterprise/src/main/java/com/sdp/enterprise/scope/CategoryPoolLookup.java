package com.sdp.enterprise.scope;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 问数据池：一个购买主体的数据池里有多少家企业、申报经营某个资格大类的又有多少家（品类有效池，PV-119）。
 * 可见范围管理的列表和“品类有效池不足的厂家”这一项监控要用。
 *
 * <p>数据池在后面的任务里做，企业模块不依赖它，所以在这里定一个接口，由应用把实现接上。
 * 现在默认的实现一律回答“没有来源”。
 */
public interface CategoryPoolLookup {

    /** 没有来源。 */
    CategoryPoolLookup UNAVAILABLE = new CategoryPoolLookup() {
        @Override
        public boolean available() {
            return false;
        }

        @Override
        public Map<Long, PoolSize> poolsOf(Collection<Long> buyerIds) {
            return Map.of();
        }

        @Override
        public List<LowPool> lowPools(int limit) {
            return List.of();
        }
    };

    /** 有没有来源。没有时另外两个方法返回空的。 */
    boolean available();

    /** 这些购买主体的数据池现在的大小。没有数据池的购买主体不放进来。 */
    Map<Long, PoolSize> poolsOf(Collection<Long> buyerIds);

    /** 品类有效池达不到最小规模的购买主体和大类，最多 limit 条。 */
    List<LowPool> lowPools(int limit);

    /**
     * 一个购买主体的数据池。
     *
     * @param enterprises 池内企业数
     * @param byCategory  大类编码 → 池内申报经营这个大类的企业数
     */
    record PoolSize(int enterprises, Map<String, Integer> byCategory) {

        public PoolSize {
            byCategory = byCategory == null ? Map.of() : Map.copyOf(byCategory);
        }

        public Optional<Integer> of(String categoryCode) {
            return Optional.ofNullable(byCategory.get(categoryCode));
        }
    }

    /**
     * 品类有效池不足的一项。
     *
     * @param poolEnterprises     池内企业数
     * @param categoryPool        品类有效池的家数
     * @param shortfall           离最小规模还差几家
     * @param directoryCandidates 名录里申报经营这个大类、可以选入的企业数
     */
    record LowPool(long buyerId, String buyerName, String categoryCode, int poolEnterprises, int categoryPool,
            int shortfall, int directoryCandidates) {
    }
}
