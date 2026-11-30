package com.sdp.common.params.disclosure;

/**
 * 品名以下查询的整周期，也就是品名以下层级可组合的最细时间粒度（PV-133；两者是同一个参数）。从细到粗。
 * 只有旬、月、季、年：不能配到日；不提供周（周和月不嵌套）。
 */
public enum DisclosureWholePeriod {

    TEN_DAY("旬", 10),
    MONTH("月", 30),
    QUARTER("季", 90),
    YEAR("年", 365);

    private final String label;
    private final int days;

    DisclosureWholePeriod(String label, int days) {
        this.label = label;
        this.days = days;
    }

    /** 给人看的名称。 */
    public String label() {
        return label;
    }

    /** 一段大约多少天，只用来比粗细。 */
    public int days() {
        return days;
    }

    /** 比 other 更细。 */
    public boolean finerThan(DisclosureWholePeriod other) {
        return days < other.days;
    }

    /** 比品名一级的这个时间粒度更细。 */
    public boolean finerThan(DisclosureTimeGrain time) {
        return days < time.days();
    }

    /** 不比这个时间粒度细的整周期里最细的那个：日、周、旬对应旬，月对应月。 */
    public static DisclosureWholePeriod atLeast(DisclosureTimeGrain time) {
        for (DisclosureWholePeriod period : values()) {
            if (!period.finerThan(time)) {
                return period;
            }
        }
        return YEAR;
    }
}
