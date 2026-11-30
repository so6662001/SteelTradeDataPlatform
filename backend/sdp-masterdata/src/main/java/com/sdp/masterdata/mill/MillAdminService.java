package com.sdp.masterdata.mill;

import com.sdp.common.paging.KeysetPage;

/**
 * 运营后台“全品类主数据工作台”（PG-O07）里生产厂家与品牌这一部分的查询。
 * 只有查询；改动走 {@link MillChangeService}，由主数据变更流程调。变更日志和材质牌号共用，在
 * {@code MaterialAdminService} 里。
 */
public class MillAdminService {

    private final BrandDictionary dictionary;

    public MillAdminService(BrandDictionary dictionary) {
        this.dictionary = dictionary;
    }

    /**
     * 品牌，按品牌标识从小到大翻页，带所属的生产厂家、适用的大类和别名。
     *
     * @param categoryCode 只要适用于这个大类的；为 null 时是全部
     */
    public KeysetPage<BrandView> brands(String categoryCode, String cursor, int pageSize) {
        return dictionary.page(categoryCode, cursor, pageSize);
    }
}
