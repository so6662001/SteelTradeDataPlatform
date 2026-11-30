package com.sdp.masterdata.mill;

import com.sdp.common.paging.KeysetPage;
import com.sdp.masterdata.mill.persistence.biz.JdbcMillStore;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 只读品牌这一张表的入口：一个品牌叫什么、启用没有、是不是标准值“无品牌”。给只要品牌名称的地方用
 * （经销企业画像里的代理品牌）：它的数据库账号只要对 md_brand 有只读权限，不用读生产厂家、适用的大类、别名那三张表。
 *
 * <p>要生产厂家、适用的大类、别名，或者要判断本厂品牌、归口上报的写法，用 {@link BrandDictionary}。
 * 每次调用都查库，没有缓存。这里不检查权限：品牌字典是平台自己维护的主数据。
 */
public class BrandNameQueries {

    /** 一次最多取多少个品牌。 */
    public static final int MAX_BATCH = 1000;

    private final JdbcMillStore store;

    public BrandNameQueries(JdbcMillStore store) {
        this.store = store;
    }

    /** 按品牌标识取一批（停用的也返回）；不存在的不在结果里。最多 {@value #MAX_BATCH} 个。 */
    public Map<Long, Brand> find(Collection<Long> brandIds) {
        if (brandIds.size() > MAX_BATCH) {
            throw new IllegalArgumentException("一次最多取 " + MAX_BATCH + " 个品牌");
        }
        Map<Long, Brand> found = new LinkedHashMap<>();
        if (!brandIds.isEmpty()) {
            store.findBrands(brandIds).forEach(brand -> found.put(brand.brandId(), brand));
        }
        return found;
    }

    /**
     * 按品牌标识从小到大一页一页读出品牌（停用的、标准值“无品牌”也在里面）。
     *
     * @param cursor   上一页给的游标；第一页为 null
     * @param pageSize 一页多少个，1 到 {@value #MAX_BATCH}
     */
    public KeysetPage<Brand> page(String cursor, int pageSize) {
        if (pageSize < 1 || pageSize > MAX_BATCH) {
            throw new IllegalArgumentException("一页 1 到 " + MAX_BATCH + " 个品牌");
        }
        return store.pageBrands(cursor, pageSize);
    }
}
