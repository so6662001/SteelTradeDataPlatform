package com.sdp.access.price;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 上传接口每种数据收哪些字段（原型 downstream/api-docs.html 的字段表；需求文档 12.3、12.4、12.7、12.8）。
 *
 * <p>这是一份白名单：清单以外的字段一律不收（DN-50 的字段最小化；US-S03 第 1 条：客户名称、业务员、成本、毛利等
 * 直接丢弃）。用白名单不用黑名单，是因为禁止字段叫什么名字各家 ERP 不一样，列不全。
 * 接口加字段时要在这里加，不加就会被丢弃——这是有意的。
 *
 * <p>字段分两组：价格组（价格、金额和它们的口径）只有开关开着、这一行是钢材而且在范围里才收；其余是平常的字段。
 * 库存快照没有价格组。
 */
public final class IngestFieldCatalog {

    /** 放规格属性的字段。它的值是一层的对象，键见 {@link #specAttrKeys()}。 */
    public static final String SPEC_ATTRS = "specAttrs";

    /** 行里的仓库编码：价格上传范围的“仓库”维度看它。 */
    public static final String WAREHOUSE_CODE = "warehouseCode";

    /** 报文最外层放行的字段。 */
    public static final String ITEMS = "items";

    /** 货品的几个字段，三种数据都有。 */
    private static final List<String> COMMON_ITEM = List.of("itemCode", "categoryName", "productName", "material",
            "spec", SPEC_ATTRS, "millName");

    private static final Set<String> SALES_LINE_PLAIN = ordered(
            List.of("sourceSystem", "docNo", "lineNo", "opType", "docType", "bizDate", WAREHOUSE_CODE,
                    "warehouseName", "warehouseRegionCode", "destRegionCode", "deliveryMode"),
            COMMON_ITEM,
            List.of("weight", "weightMode", "quantity", "quantityUnit", "customerType", "customerIndustry",
                    "updatedAt"));

    private static final Set<String> SALES_LINE_PRICE = ordered(
            List.of("unitPrice", "amount", "taxIncluded", "taxRate", "priceTerm", "provisional", "paymentTerm"));

    private static final Set<String> DAILY_PLAIN = ordered(
            List.of("warehouseRegionCode", WAREHOUSE_CODE, "warehouseName", "destRegionCode", "deliveryMode"),
            COMMON_ITEM,
            List.of("weightMode", "customerType", "customerIndustry", "netWeight", "outWeight", "returnWeight",
                    "quantity", "netQuantity", "quantityUnit", "outQuantity", "returnQuantity", "bandDictVersion",
                    "lineCount"));

    private static final Set<String> DAILY_PRICE = ordered(
            List.of("amount", "taxIncluded", "priceTerm", "provisional"));

    private static final Set<String> INVENTORY_PLAIN = ordered(
            List.of(WAREHOUSE_CODE, "warehouseName", "warehouseRegionCode"),
            COMMON_ITEM,
            List.of("weight", "quantity", "quantityUnit", "stockType", "ageBand"));

    /** specAttrs 里收的键（原型“字段字典 · 统计维度字段”）。 */
    private static final Set<String> SPEC_ATTR_KEYS = ordered(
            List.of("diameter", "thickness", "width", "length", "outerDiameter", "nominalSize", "wallThickness",
                    "sideA", "sideB", "sectionModel", "unitWeightKg", "unitWeightBasis", "negTolerancePct"));

    private static final Set<String> SALES_LINE_ENVELOPE = ordered(List.of(ITEMS));

    private static final Set<String> DAILY_ENVELOPE = ordered(
            List.of("sourceSystem", "bizDate", "summaryBatchNo", "seq", "isLast", ITEMS));

    private static final Set<String> INVENTORY_ENVELOPE = ordered(
            List.of("sourceSystem", "snapshotDate", "snapshotBatchNo", "seq", "isLast", ITEMS));

    private IngestFieldCatalog() {
    }

    /** 这种数据的行里收的平常字段。 */
    public static Set<String> plainFields(IngestDataType type) {
        return switch (type) {
            case SALES_LINE -> SALES_LINE_PLAIN;
            case SALES_DAILY_SUMMARY -> DAILY_PLAIN;
            case INVENTORY_SNAPSHOT -> INVENTORY_PLAIN;
        };
    }

    /** 这种数据的行里的价格组；库存快照没有，是空的。 */
    public static Set<String> priceFields(IngestDataType type) {
        return switch (type) {
            case SALES_LINE -> SALES_LINE_PRICE;
            case SALES_DAILY_SUMMARY -> DAILY_PRICE;
            case INVENTORY_SNAPSHOT -> Set.of();
        };
    }

    /** 这种数据的报文最外层收的字段。 */
    public static Set<String> envelopeFields(IngestDataType type) {
        return switch (type) {
            case SALES_LINE -> SALES_LINE_ENVELOPE;
            case SALES_DAILY_SUMMARY -> DAILY_ENVELOPE;
            case INVENTORY_SNAPSHOT -> INVENTORY_ENVELOPE;
        };
    }

    public static Set<String> specAttrKeys() {
        return SPEC_ATTR_KEYS;
    }

    @SafeVarargs
    private static Set<String> ordered(List<String>... groups) {
        Set<String> all = new LinkedHashSet<>();
        for (List<String> group : groups) {
            all.addAll(group);
        }
        return Collections.unmodifiableSet(all);
    }
}
