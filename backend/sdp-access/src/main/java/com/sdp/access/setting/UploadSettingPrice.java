package com.sdp.access.setting;

import java.util.List;

/**
 * “上传设置查询”里的价格上传部分（原型 downstream/api-docs.html 的 priceUpload）。
 *
 * <p>价格上传的开关和范围是 T-M2-05 的事，这里只定了给 ERP 看的形状：没开时 scope、defaults 都是 null。
 *
 * @param enabled  企业是否已开启价格上传
 * @param scope    价格上传范围；没开时为 null
 * @param defaults 价格口径默认值；没开时为 null
 */
public record UploadSettingPrice(boolean enabled, Scope scope, Defaults defaults) {

    /** 没有开启价格上传。价格上传默认关闭（US-D14 第 1 条）。 */
    public static final UploadSettingPrice OFF = new UploadSettingPrice(false, null, null);

    /** 价格上传范围：大类、品名、品牌（生产厂家）、仓库。范围外的价格字段平台丢弃不落盘。 */
    public record Scope(List<String> categories, List<String> products, List<String> mills,
                        List<String> warehouses) {

        public Scope {
            categories = List.copyOf(categories);
            products = List.copyOf(products);
            mills = List.copyOf(mills);
            warehouses = List.copyOf(warehouses);
        }
    }

    /** 价格口径默认值：是否含税、价格条件、计重方式。 */
    public record Defaults(boolean taxIncluded, String priceTerm, String weightMode) {
    }
}
