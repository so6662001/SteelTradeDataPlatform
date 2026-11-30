package com.sdp.datagen.scale;

/**
 * 下游企业的规模档，照 docs/dev/performance.md 第 1 节：占比和单家日均行数。
 */
public enum SizeClass {

    SMALL("小型", 700, 30, 200),
    MEDIUM("中型", 250, 250, 1_500),
    LARGE("大型", 50, 1_300, 6_000);

    private final String label;
    private final int sharePermille;
    private final int salesRowsPerDay;
    private final int inventoryRowsPerDay;

    SizeClass(String label, int sharePermille, int salesRowsPerDay, int inventoryRowsPerDay) {
        this.label = label;
        this.sharePermille = sharePermille;
        this.salesRowsPerDay = salesRowsPerDay;
        this.inventoryRowsPerDay = inventoryRowsPerDay;
    }

    public String label() {
        return label;
    }

    /** 在下游企业里占千分之几（小型 70%、中型 25%、大型 5%）。 */
    public int sharePermille() {
        return sharePermille;
    }

    /** 单家每天的销售行数。 */
    public int salesRowsPerDay() {
        return salesRowsPerDay;
    }

    /** 单家每天的库存行数。 */
    public int inventoryRowsPerDay() {
        return inventoryRowsPerDay;
    }
}
