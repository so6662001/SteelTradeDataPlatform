package com.sdp.disclosure;

import java.util.Objects;

/**
 * 一个度量：量的是什么，按什么计量。度量不同的贡献各判各的，互不影响，也不能合并。
 *
 * @param kind     销量、库存量还是有价销量
 * @param metering 吨位，或者数量加数量单位
 */
public record Measure(MeasureKind kind, Metering metering) {

    public Measure {
        Objects.requireNonNull(kind, "度量不能为空");
        Objects.requireNonNull(metering, "计量方式不能为空");
    }

    public static Measure salesTonnage() {
        return new Measure(MeasureKind.SALES, Metering.tonnage());
    }

    public static Measure inventoryTonnage() {
        return new Measure(MeasureKind.INVENTORY, Metering.tonnage());
    }

    public static Measure pricedSalesTonnage() {
        return new Measure(MeasureKind.PRICED_SALES, Metering.tonnage());
    }

    public static Measure salesQuantity(String quantityUnit) {
        return new Measure(MeasureKind.SALES, Metering.quantity(quantityUnit));
    }

    public static Measure inventoryQuantity(String quantityUnit) {
        return new Measure(MeasureKind.INVENTORY, Metering.quantity(quantityUnit));
    }
}
