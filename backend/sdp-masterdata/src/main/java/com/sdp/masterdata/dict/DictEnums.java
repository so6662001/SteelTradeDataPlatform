package com.sdp.masterdata.dict;

import com.sdp.masterdata.dict.DictItems.EnumItem;
import com.sdp.masterdata.dict.DictItems.EnumValue;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;

/**
 * 枚举字典的内容：上传字段里取值固定的那几个，照原型“接口文档”页的“枚举取值”表。
 *
 * <p>这些取值没有表，写在代码里，所以它的变化不走主数据变更流程，也就没有人去涨 {@code md_dict_version} 里 enum
 * 那一行（OQ-196）。办法是把内容的指纹拼进版本号（{@link DictVersionRule#enums}）：发版改了这里，
 * ERP 看到的版本号自己就变了，不用谁记得去改库。
 */
public final class DictEnums {

    private static final List<EnumItem> ITEMS = List.of(
            item("opType", pair("UPSERT", "新增或更新"), pair("VOID", "作废")),
            item("docType", pair("SALE_OUT", "销售出库"), pair("SALE_RETURN", "销售退货")),
            item("deliveryMode", same("自提"), same("配送"), same("厂家直发")),
            item("weightMode", same("理计"), same("磅计")),
            item("customerType", same("终端"), same("贸易商")),
            item("customerIndustry", same("房屋建筑"), same("基础设施"), same("机械制造"), same("汽车"), same("家电"),
                    same("能源"), same("造船"), same("其他")),
            item("priceTerm", pair("EX_WAREHOUSE", "仓库自提价"), pair("DELIVERED", "送到价（含运费）")),
            item("stockType", same("自有现货"), same("已售未提"), same("在途")),
            item("ageBand", same("0–30"), same("31–60"), same("61–90"), same("90 天以上")),
            item("dataType", pair("SALES", "销售"), pair("INVENTORY", "库存")),
            item("grain", pair("LINE", "行级模式"), pair("DAILY_SUMMARY", "日汇总模式")));

    private static final String FINGERPRINT = fingerprintOf(ITEMS);

    private DictEnums() {
    }

    public static List<EnumItem> items() {
        return ITEMS;
    }

    /** 内容的指纹，8 位十六进制。内容不变它就不变，和机器、启动的先后无关。 */
    public static String fingerprint() {
        return FINGERPRINT;
    }

    static String fingerprintOf(List<EnumItem> items) {
        StringBuilder text = new StringBuilder();
        for (EnumItem item : items) {
            text.append(item.field()).append('\n');
            for (EnumValue value : item.values()) {
                text.append('\t').append(value.value()).append('\t').append(value.label()).append('\n');
            }
        }
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(text.toString().getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest, 0, 4);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static EnumItem item(String field, EnumValue... values) {
        return new EnumItem(field, List.of(values));
    }

    private static EnumValue pair(String value, String label) {
        return new EnumValue(value, label);
    }

    /** 上传时填的就是中文的那几个：取值和显示的文字一样。 */
    private static EnumValue same(String value) {
        return new EnumValue(value, value);
    }
}
