package com.sdp.common.params.disclosure;

/**
 * 最细可查的规格层级，从粗到细。和标准化深度对应（需求 10.4、PV-63）：品名是 L2，材质是 L3，规格段是 L4。
 * 管材、板材这类不分段的模板，“规格段”指规格和实际取值那一层。
 * 到单一规格（L5）的开放不在这里：那是按品名、按维度逐项评估后开放的（PV-112），不是大类一级的配置。
 */
public enum DisclosureSpecLevel {

    PRODUCT("品名", 2),
    MATERIAL("材质", 3),
    SPEC_BAND("规格段", 4);

    private final String label;
    private final int depth;

    DisclosureSpecLevel(String label, int depth) {
        this.label = label;
        this.depth = depth;
    }

    /** 给人看的名称。 */
    public String label() {
        return label;
    }

    /** 要查到这一层，大类的标准化深度至少要到多少。 */
    public int depth() {
        return depth;
    }

    /** 比 other 更细（查得更深）。 */
    public boolean finerThan(DisclosureSpecLevel other) {
        return depth > other.depth;
    }

    /** 可以查到品名以下（材质、规格段）。 */
    public boolean belowProduct() {
        return this != PRODUCT;
    }
}
