package com.sdp.enterprise.qualification;

/**
 * 材料清单项适用的品类（原型“材料清单配置”）。
 */
public enum MaterialScope {

    /** 整份申请交一份。 */
    ALL("全部品类"),
    /** 每个申报的钢材大类各交一份。 */
    STEEL_EACH("钢材各大类"),
    /** 每个申报的非钢材大类各交一份。 */
    NON_STEEL_EACH("非钢材各大类");

    private final String label;

    MaterialScope(String label) {
        this.label = label;
    }

    /** 原型里的叫法。 */
    public String label() {
        return label;
    }
}
