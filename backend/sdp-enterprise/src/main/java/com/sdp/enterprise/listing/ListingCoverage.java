package com.sdp.enterprise.listing;

/**
 * 数据覆盖声明（DN-03）：企业声明自己上传的是全部数据还是一部分。选项照原型 downstream/visibility.html 的六项。
 * 枚举名会写进数据库，定了以后不要改。
 */
public enum ListingCoverage {

    FULL("全量上传"),
    MAIN_CATEGORY("部分上传：仅主营大类"),
    DESIGNATED_WAREHOUSE("部分上传：指定仓库"),
    DESIGNATED_BRAND("部分上传：指定品牌"),
    MAIN_CATEGORY_AND_WAREHOUSE("部分上传：仅主营大类、指定仓库"),
    MAIN_CATEGORY_AND_BRAND("部分上传：仅主营大类、指定品牌");

    private final String label;

    ListingCoverage(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
