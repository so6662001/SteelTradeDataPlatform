package com.sdp.enterprise.listing;

/**
 * 规模档（钢材）：按年销售吨位分五档（DN-130），各档含下界、不含上界。
 *
 * <p>档位照原型 downstream/visibility.html 的五档；PRD 08 第 7 节的参数清单里没有它，所以是固定的，不是参数。
 * 枚举名会写进数据库，定了以后不要改。
 */
public enum SteelScaleBand {

    BELOW_5("5 万吨以下"),
    FROM_5_TO_20("5–20 万吨"),
    FROM_20_TO_50("20–50 万吨"),
    FROM_50_TO_100("50–100 万吨"),
    ABOVE_100("100 万吨以上");

    private final String label;

    SteelScaleBand(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
