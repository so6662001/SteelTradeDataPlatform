package com.sdp.common.params;

/**
 * 两个数值参数之间的约束：lower 的取值不能大于 upper 的取值。
 *
 * @param lower   取值应当较小的参数
 * @param upper   取值应当较大的参数
 * @param message 不满足时给提交的人看的说明
 */
public record ParamConstraint(ParamDefinition lower, ParamDefinition upper, String message) {

    public boolean involves(ParamDefinition definition) {
        return lower.equals(definition) || upper.equals(definition);
    }

    /** 约束里的另一个参数。 */
    public ParamDefinition other(ParamDefinition definition) {
        return lower.equals(definition) ? upper : lower;
    }

    /** definition 取 value、另一个参数取 otherValue 时满足不满足。 */
    public boolean holds(ParamDefinition definition, String value, String otherValue) {
        String low = lower.equals(definition) ? value : otherValue;
        String high = lower.equals(definition) ? otherValue : value;
        return lower.asDecimal(low).compareTo(upper.asDecimal(high)) <= 0;
    }
}
