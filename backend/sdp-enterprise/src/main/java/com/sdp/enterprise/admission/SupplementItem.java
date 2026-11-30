package com.sdp.enterprise.admission;

/**
 * 退回补充时要企业补充的内容（原型准入审核弹窗的“需要补充”）。
 */
public enum SupplementItem {

    CERTIFICATION("货袋子企业认证"),
    AGREEMENT("签署《数据授权协议》"),
    CATEGORY_NOTE("经营大类的说明"),
    OTHER("其他");

    private final String label;

    SupplementItem(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
