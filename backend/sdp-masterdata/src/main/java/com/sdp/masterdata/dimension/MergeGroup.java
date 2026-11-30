package com.sdp.masterdata.dimension;

import java.util.List;

/**
 * 一个规格合并组（MD-37）：组内规格的数据合在一起，对上游是一行。
 *
 * @param groupId 组的标识
 * @param family  哪个品名族的（归一方式相同的品名共用）
 * @param members 成员规格的标准写法，按两边之和从小到大、小边小的在前
 */
public record MergeGroup(long groupId, DimDef.SpecNorm family, List<String> members) {

    public MergeGroup {
        members = List.copyOf(members);
    }

    /** 组的名称：成员用“/”连起来，如 40*80/60*60。 */
    public String name() {
        return String.join("/", members);
    }
}
