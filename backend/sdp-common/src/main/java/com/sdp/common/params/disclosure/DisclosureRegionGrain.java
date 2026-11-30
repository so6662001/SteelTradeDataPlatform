package com.sdp.common.params.disclosure;

/**
 * 披露的地区粒度，从细到粗。和全平台参数“最细地区粒度”（disclosure.finestRegion）的选项编码一样。
 */
public enum DisclosureRegionGrain {

    CITY("地级市"),
    PROVINCE("省");

    private final String label;

    DisclosureRegionGrain(String label) {
        this.label = label;
    }

    /** 给人看的名称。 */
    public String label() {
        return label;
    }

    /** 比 other 更细。 */
    public boolean finerThan(DisclosureRegionGrain other) {
        return ordinal() < other.ordinal();
    }

    /** 两个里面较粗的那个。 */
    public DisclosureRegionGrain coarser(DisclosureRegionGrain other) {
        return finerThan(other) ? other : this;
    }
}
