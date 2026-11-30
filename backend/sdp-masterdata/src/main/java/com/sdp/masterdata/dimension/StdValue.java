package com.sdp.masterdata.dimension;

import java.math.BigDecimal;

/**
 * 标准规格清单、标准取值表里的一行（PRD 05 第 3 节 STANDARD_VALUE，MD-26、MD-34）。
 *
 * @param valueId     标识
 * @param productId   品名
 * @param dimId       维度
 * @param code        标准写法：规格如 DN50、50*100、Φ108；数值取值是去掉末尾的 0 的数
 * @param matchKey    匹配用的写法，见 {@link SpecKeys#key}
 * @param numValue    数值取值的数值；规格为 null
 * @param displayName 显示的写法
 * @param sortNo      排序号
 * @param status      候选、已启用、停用
 * @param rowVersion  行的版本号，每次变更加 1
 */
public record StdValue(long valueId, long productId, long dimId, String code, String matchKey, BigDecimal numValue,
                       String displayName, int sortNo, Status status, int rowVersion) {

    /** 取值的状态。只有已启用的参与归一和披露。 */
    public enum Status {
        /** 候选：上传里出现过、还没有评审入表（MD-27）。 */
        CANDIDATE,
        ENABLED,
        DISABLED
    }

    public boolean enabled() {
        return status == Status.ENABLED;
    }
}
