package com.sdp.disclosure;

import java.util.Objects;

/**
 * 计量方式：吨位，或者数量加数量单位。吨位和数量各自判定（PV-89）；吨位和数量不相加，
 * 不同的数量单位不相加，所以计量方式不同的贡献不能合并。
 *
 * @param type         吨位还是数量
 * @param quantityUnit 数量单位的编码；吨位时为 null
 */
public record Metering(Type type, String quantityUnit) {

    /** 计量类型。 */
    public enum Type {
        /** 吨位：按吨统计的钢材。 */
        TONNAGE,
        /** 数量：非钢材，按品名的标准数量单位。 */
        QUANTITY
    }

    private static final Metering TONNAGE = new Metering(Type.TONNAGE, null);

    public Metering {
        Objects.requireNonNull(type, "计量类型不能为空");
        if (type == Type.TONNAGE && quantityUnit != null) {
            throw new IllegalArgumentException("吨位没有数量单位");
        }
        if (type == Type.QUANTITY && (quantityUnit == null || quantityUnit.isBlank())) {
            throw new IllegalArgumentException("按数量计量时要给出数量单位");
        }
    }

    public static Metering tonnage() {
        return TONNAGE;
    }

    public static Metering quantity(String quantityUnit) {
        return new Metering(Type.QUANTITY, quantityUnit);
    }
}
