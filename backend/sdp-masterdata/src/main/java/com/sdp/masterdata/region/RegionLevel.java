package com.sdp.masterdata.region;

/**
 * 行政区划的层级。对上游最细披露到地级；县级只用于仓库地址归属（需求 3.7、10.2）。
 */
public enum RegionLevel {

    PROVINCE(1),
    CITY(2),
    DISTRICT(3);

    private final int code;

    RegionLevel(int code) {
        this.code = code;
    }

    /** 表里存的数字：1 省级，2 地级，3 县级。 */
    public int code() {
        return code;
    }

    public static RegionLevel of(int code) {
        for (RegionLevel level : values()) {
            if (level.code == code) {
                return level;
            }
        }
        throw new IllegalArgumentException("不认识的行政区划层级：" + code);
    }

    /** 上一级；省级没有上一级，返回 null。 */
    public RegionLevel parent() {
        return this == PROVINCE ? null : values()[ordinal() - 1];
    }
}
