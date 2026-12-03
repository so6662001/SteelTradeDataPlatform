package com.sdp.access.price;

/**
 * 价格口径默认值（DN-76、US-D14 第 5 条）：上传的价格没有带口径时按它算。
 *
 * @param taxIncluded 是否含税
 * @param term        价格条件
 * @param weightMode  计重方式
 */
public record PriceDefaults(boolean taxIncluded, Term term, WeightMode weightMode) {

    /** 没有设置过时的默认值：含税、仓库自提价、理计（原型 downstream/upload-settings.html 价格一块的初始选项）。 */
    public static final PriceDefaults INITIAL = new PriceDefaults(true, Term.EX_WAREHOUSE, WeightMode.THEORETICAL);

    public PriceDefaults {
        if (term == null || weightMode == null) {
            throw new IllegalArgumentException("价格条件、计重方式都要有");
        }
    }

    /** 价格条件。取值和上传接口的 priceTerm 一样（原型 api-docs.html 的字段字典）。 */
    public enum Term {

        EX_WAREHOUSE("仓库自提价"),
        DELIVERED("送到价");

        private final String label;

        Term(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    /** 计重方式。上传接口 weightMode 的取值是“理计”“磅计”（原型 api-docs.html 的字段字典），{@link #wire()} 给的就是它。 */
    public enum WeightMode {

        THEORETICAL("理计"),
        SCALE("磅计");

        private final String wire;

        WeightMode(String wire) {
            this.wire = wire;
        }

        /** 上传报文和“上传设置查询”里的写法。 */
        public String wire() {
            return wire;
        }
    }
}
