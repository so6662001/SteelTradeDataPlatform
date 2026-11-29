package com.sdp.masterdata.region;

import java.util.List;

/**
 * 用来和字典比对的一份行政区划清单：由操作的人从官方文件整理出来。
 *
 * @param version    版本标签，给人看的
 * @param sourceNote 数据来源的说明
 * @param full       清单是不是完整的，见 {@link RegionSyncPlanner}
 * @param entries    清单里的代码
 * @param retired    明确要停用的代码
 */
public record RegionSyncInput(String version, String sourceNote, boolean full, List<Entry> entries,
                              List<Retire> retired) {

    /** 清单最多多少个代码。全国到县级三千多个，留了余量。 */
    public static final int MAX_ENTRIES = 6000;
    public static final int MAX_RETIRED = 1000;

    public RegionSyncInput {
        entries = entries == null ? List.of() : List.copyOf(entries);
        retired = retired == null ? List.of() : List.copyOf(retired);
    }

    /**
     * 清单里的一个代码。
     *
     * @param code       行政区划代码
     * @param name       名称
     * @param level      层级
     * @param parentCode 上级的代码；省级不写
     */
    public record Entry(String code, String name, RegionLevel level, String parentCode) {
    }

    /**
     * 明确要停用的一个代码。
     *
     * @param code          要停用的代码
     * @param successorCode 并入了哪个代码；不知道时为 null
     */
    public record Retire(String code, String successorCode) {
    }
}
