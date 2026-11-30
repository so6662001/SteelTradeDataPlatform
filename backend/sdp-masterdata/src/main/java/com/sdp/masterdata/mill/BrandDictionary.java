package com.sdp.masterdata.mill;

import com.sdp.common.paging.KeysetPage;
import java.util.Collection;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * 生产厂家与品牌字典的只读入口。配置了业务库的应用里自动有（业务后台以外的应用要真的去读，还要先给它的数据库账号表级只读授权）。
 *
 * <p>给上传校验（M2）、字典缓存（T-M1-06）和按品牌披露（D-08）用。每次调用都查库，没有缓存；要更快由字典缓存在这个入口上面做。
 *
 * <p><b>本厂品牌</b>（MD-31）在这里只回答“是不是”，披露什么、怎么披露不在这里。一个品牌在一个大类里是一个购买主体的本厂品牌，要同时满足：
 * <ol>
 *   <li>品牌是启用的，不是标准值“无品牌”；</li>
 *   <li>品牌登记在这个购买主体的某一家企业名下（调用方把购买主体的成员企业都给进来，含归并的关联企业）；</li>
 *   <li>这个大类是品牌适用的大类；</li>
 *   <li>这个大类在这些企业现在有效的厂家资格大类里（{@link QualifiedCategoryLookup}）。</li>
 * </ol>
 * 任何一条不满足都不是本厂品牌，按“其他品牌”处理。查不到、说不清的一律答“不是”。
 */
public interface BrandDictionary {

    /**
     * 企业上报的生产厂家或品牌写法，在一个大类里归到哪个品牌。按归一以后的写法精确匹配品牌名称和别名，不做模糊匹配；
     * 只在品牌适用的大类里匹配，同一个写法在不同的大类里可以归到不同的品牌。
     *
     * @param categoryCode 大类编码
     * @param reported     上报的写法
     * @return 归到的品牌；写法是空的、这个大类里没有登记过、或者登记的品牌已经停用，都是归不了
     */
    Optional<BrandMatch> resolve(String categoryCode, String reported);

    /**
     * 一个大类里的一批写法一起归。
     *
     * @param reported 上报的写法，最多 {@value #MAX_BATCH} 个不同的
     * @return 归得上的那些：键是上报的原样；归不了的不在结果里
     */
    Map<String, BrandMatch> resolveAll(String categoryCode, Collection<String> reported);

    /**
     * 这个品牌在这个大类里是不是这些企业的本厂品牌。条件见类说明。
     *
     * @param enterpriseIds 一个购买主体的成员企业（货袋子的企业标识），含归并的关联企业
     */
    boolean isOwnBrand(Collection<Long> enterpriseIds, long brandId, String categoryCode);

    /** 单独一家企业的写法。 */
    default boolean isOwnBrand(long enterpriseId, long brandId, String categoryCode) {
        return isOwnBrand(Set.of(enterpriseId), brandId, categoryCode);
    }

    /**
     * 这些企业在这个大类里的全部本厂品牌。条件见类说明。
     *
     * @param enterpriseIds 一个购买主体的成员企业，含归并的关联企业
     * @return 品牌标识；一个都没有时是空的
     */
    Set<Long> ownBrandIds(Collection<Long> enterpriseIds, String categoryCode);

    /** 一个品牌连同生产厂家、适用的大类和别名；停用的也返回。 */
    Optional<BrandView> find(long brandId);

    /**
     * 按品牌标识从小到大一页一页读出品牌（停用的也在里面），给页面和字典缓存用。
     *
     * @param categoryCode 只要适用于这个大类的；为 null 时是全部
     * @param cursor       上一页给的游标；第一页为 null
     * @param pageSize     一页多少个品牌
     */
    KeysetPage<BrandView> page(String categoryCode, String cursor, int pageSize);

    /** {@link #resolveAll} 一次最多多少个不同的写法。 */
    int MAX_BATCH = 1000;
}
