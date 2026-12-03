package com.sdp.access.price;

/**
 * 上传接口收的三种数据（原型 downstream/api-docs.html；需求文档 12.3、12.4）。字段清单各不一样，见 {@link IngestFieldCatalog}。
 */
public enum IngestDataType {

    /** 行级销售数据（POST /openapi/v1/sales/lines）。 */
    SALES_LINE,

    /** 销售日汇总记录（POST /openapi/v1/sales/daily-summary）。 */
    SALES_DAILY_SUMMARY,

    /** 库存快照（POST /openapi/v1/inventory/snapshot）。没有价格字段。 */
    INVENTORY_SNAPSHOT
}
