package com.sdp.common.params.disclosure;

/**
 * 品名一级及以上的披露时间粒度，从细到粗。粗细按一段的长度比：周（7 天）比旬（10 天）细。
 *
 * <p>全平台参数“最细时间粒度”（disclosure.finestTime）的“日，T+1”“日，T+3”说的是日粒度的数据晚几天出，
 * 粒度都是日，对应这里的 {@link #DAY}。
 */
public enum DisclosureTimeGrain {

    DAY("日", 1),
    WEEK("周", 7),
    TEN_DAY("旬", 10),
    MONTH("月", 30);

    private final String label;
    private final int days;

    DisclosureTimeGrain(String label, int days) {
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
    public boolean finerThan(DisclosureTimeGrain other) {
        return days < other.days;
    }

    /** 两个里面较粗的那个。 */
    public DisclosureTimeGrain coarser(DisclosureTimeGrain other) {
        return finerThan(other) ? other : this;
    }
}
