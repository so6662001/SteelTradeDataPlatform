package com.sdp.enterprise.admission;

/**
 * 一个大类编码在品类里的情况。
 *
 * @param categoryCode 大类编码
 * @param name         大类名称；品类里没有这个编码时就是编码本身
 * @param exists       品类里有没有这个大类
 * @param enabled      启用没有
 * @param accepted     现在在不在受理范围内（MD-16）。不存在、没启用的一定是 false
 * @param steel        是不是钢材
 */
public record CategoryAcceptance(String categoryCode, String name, boolean exists, boolean enabled, boolean accepted,
        boolean steel) {

    public CategoryAcceptance {
        if (categoryCode == null || categoryCode.isBlank()) {
            throw new IllegalArgumentException("大类编码不能为空");
        }
        if ((!exists || !enabled) && accepted) {
            throw new IllegalArgumentException("不存在或没启用的大类不可能在受理范围内：" + categoryCode);
        }
        name = name == null || name.isBlank() ? categoryCode : name;
    }

    /** 品类里没有的编码。 */
    public static CategoryAcceptance unknown(String categoryCode) {
        return new CategoryAcceptance(categoryCode, categoryCode, false, false, false, false);
    }

    /** 能不能申报：存在而且启用。在不在受理范围内不影响申报，只影响审核的结论。 */
    public boolean declarable() {
        return exists && enabled;
    }
}
