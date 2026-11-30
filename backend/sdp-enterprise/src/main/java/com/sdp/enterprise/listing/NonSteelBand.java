package com.sdp.enterprise.listing;

/**
 * 规模档（非钢材）的一档：按年销售额，单位万元，含下界、不含上界（DN-130）。
 * 分界值由运营调整（PRD 08 第 7.7 节，N-83），所以一档用上下界表示，不用固定的编码。
 *
 * @param lowerWan 下界（万元）；最低一档是 0
 * @param upperWan 上界（万元）；最高一档没有上界，为 null
 */
public record NonSteelBand(int lowerWan, Integer upperWan) {

    private static final int YI = 10_000;

    public NonSteelBand {
        if (lowerWan < 0 || (upperWan != null && upperWan <= lowerWan)) {
            throw new IllegalArgumentException("规模档的上下界不对");
        }
    }

    /** 这一档是不是整个落在 other 里面。 */
    public boolean within(NonSteelBand other) {
        return lowerWan >= other.lowerWan
                && (other.upperWan == null || (upperWan != null && upperWan <= other.upperWan));
    }

    /** 给人看的写法：“500 万元以下”“500–2000 万元”“2000 万–1 亿元”“1 亿元以上”。 */
    public String label() {
        if (upperWan == null) {
            return amount(lowerWan) + "元以上";
        }
        if (lowerWan == 0) {
            return amount(upperWan) + "元以下";
        }
        if (unit(lowerWan).equals(unit(upperWan))) {
            return number(lowerWan) + "–" + amount(upperWan) + "元";
        }
        return amount(lowerWan) + "–" + amount(upperWan) + "元";
    }

    private static String amount(int wan) {
        return number(wan) + " " + unit(wan);
    }

    private static String number(int wan) {
        return Integer.toString(wan % YI == 0 && wan > 0 ? wan / YI : wan);
    }

    private static String unit(int wan) {
        return wan % YI == 0 && wan > 0 ? "亿" : "万";
    }
}
