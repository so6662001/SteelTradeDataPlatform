package com.sdp.access.setting;

/**
 * 企业对焊管、镀锌管规格写法的声明（DN-131；PRD V1.3 的 US-D36）：只写数值的规格报的是什么。
 *
 * <p>声明只在只有规格原文、或者只写一个数值时起作用；结构化字段 nominalSize、outerDiameter 已经分别填写的不受它影响。
 * 归一时怎么用是 T-M2-09 的事，这里只管存和取。
 */
public enum SpecWriting {

    /** 自动识别：先看是不是对照表里的外径，再看是不是公称口径；两边都对得上的进待归一队列。 */
    AUTO("自动识别"),

    /** 公称口径：只写数值的一律当作公称口径，不再按外径匹配。 */
    NOMINAL("公称口径"),

    /** 外径：按对照表和匹配容差归到公称口径，对不上的进待归一队列。 */
    OUTER_DIAMETER("外径");

    /** 没有声明过的按自动识别。 */
    public static final SpecWriting DEFAULT = AUTO;

    private final String label;

    SpecWriting(String label) {
        this.label = label;
    }

    /** 给人看的叫法，写进审计的。 */
    public String label() {
        return label;
    }
}
