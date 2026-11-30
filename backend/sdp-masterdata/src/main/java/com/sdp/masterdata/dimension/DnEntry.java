package com.sdp.masterdata.dimension;

import java.math.BigDecimal;

/**
 * 公称口径与外径对照表的一行（MD-38）。
 *
 * @param mapId    标识
 * @param dnCode   公称口径的标准写法，如 DN50
 * @param kind     标准外径、企业常报的外径写法、英制或俗称
 * @param matchKey 匹配用的写法，见 {@link SpecKeys#odKey}、{@link SpecKeys#inchKey}
 * @param text     显示的写法
 * @param numValue 外径的数值，毫米；叫法为 null
 */
public record DnEntry(long mapId, String dnCode, Kind kind, String matchKey, String text, BigDecimal numValue) {

    /** 对照表里的一行是什么。 */
    public enum Kind {
        /** 标准外径。一个公称口径只有一个，建了以后不能改。 */
        STD_OD,
        /** 企业常报的外径写法。 */
        OD,
        /** 英制或俗称，如 2"、2寸。 */
        INCH;

        public boolean outerDiameter() {
            return this != INCH;
        }
    }
}
