package com.sdp.access.rule;

/**
 * 上传条件规则分两种数据各配各的（DN-20）。编码和开放接口的 dataType 一样（原型 downstream/api-docs.html）。
 */
public enum UploadRuleDataType {

    SALES("销售"),
    INVENTORY("库存");

    private final String label;

    UploadRuleDataType(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
