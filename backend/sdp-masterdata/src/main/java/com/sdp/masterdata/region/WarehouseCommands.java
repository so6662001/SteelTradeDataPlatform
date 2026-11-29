package com.sdp.masterdata.region;

import java.util.List;

/**
 * 标准仓库管理的几个入参和结果。
 */
public final class WarehouseCommands {

    /** 名称、别名最长多少个字符。 */
    public static final int MAX_NAME_LENGTH = 64;
    public static final int MAX_ADDRESS_LENGTH = 200;
    /** 一个仓库最多多少个别名〔自行决定〕。 */
    public static final int MAX_ALIASES = 50;

    private WarehouseCommands() {
    }

    /**
     * 新增标准仓库。
     *
     * @param name         标准名称
     * @param cityCode     所在的地级代码
     * @param districtCode 所在的县级代码，可以为 null
     * @param address      详细地址，可以为 null
     * @param aliases      别名，可以为 null
     * @param status       启用或停用；为 null 时是启用
     */
    public record Create(String name, String cityCode, String districtCode, String address, List<String> aliases,
                         WarehouseStatus status) {
    }

    /**
     * 修改标准仓库。所在地区不能改。
     *
     * @param name    标准名称
     * @param address 详细地址
     * @param aliases 修改以后的全部别名
     * @param status  启用或停用
     */
    public record Update(String name, String address, List<String> aliases, WarehouseStatus status) {
    }

    /**
     * 列表的查询条件。
     *
     * @param regionCode    只看这个地区里的，可以是省级、地级、县级代码；可以为 null
     * @param keyword       名称或别名里包含的字，或者编码的开头几位；可以为 null
     * @param status        只看这个状态的；为 null 时看启用和停用的
     * @param suspectedOnly 只看疑似重复的
     * @param cursor        上一页返回的游标；第一页为 null
     * @param pageSize      每页多少条
     */
    public record Query(String regionCode, String keyword, WarehouseStatus status, boolean suspectedOnly,
                        String cursor, int pageSize) {
    }

    /**
     * 列表的一页。
     *
     * @param items            这一页的仓库
     * @param nextCursor       取下一页用的游标；没有下一页时为 null
     * @param keywordTruncated 关键字匹配到的仓库太多，只在前一部分里筛选
     */
    public record Page(List<WarehouseView> items, String nextCursor, boolean keywordTruncated) {
    }

    /**
     * 合并的影响评估。企业数、映射条数、历史数据量要等企业的仓库映射和数据接收做出来以后才有，这里没有。
     *
     * @param source         被合并的仓库
     * @param target         合并到的仓库
     * @param aliasMoveCount 要迁到目标仓库的词数：被合并仓库的名称加上它的别名
     */
    public record MergePreview(WarehouseView source, WarehouseView target, int aliasMoveCount) {
    }

    /**
     * 标准仓库概况。
     *
     * @param enabled    启用的
     * @param disabled   停用的
     * @param merged     已合并的
     * @param suspected  启用的里面疑似重复的
     * @param aliasCount 别名的个数，不含标准名称
     */
    public record Summary(int enabled, int disabled, int merged, int suspected, int aliasCount) {
    }
}
