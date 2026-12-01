package com.sdp.access.rule;

/**
 * 条件的运算。编码就是开放接口里 op 的写法（原型的返回示例里有 IN、GTE、GT）。
 */
public enum UploadRuleOp {

    /** 取值在清单里。 */
    IN,
    /** 不早于（只有业务日期起点用）。 */
    GTE,
    /** 大于。 */
    GT,
    /** 小于。 */
    LT,
    /** 介于：下限含，上限不含。 */
    BETWEEN
}
