package com.sdp.common.params;

/**
 * 参数取值的类型。取值在库里、接口里一律是字符串，按类型检查和解读。
 */
public enum ParamValueType {

    /** 整数 */
    INTEGER,
    /** 小数 */
    DECIMAL,
    /** 从选项里选一个，取值是选项的编码 */
    CHOICE,
    /** 时点，HH:mm */
    TIME,
    /** 一组整数，逗号分隔，例如区间的分界值 */
    INT_LIST
}
