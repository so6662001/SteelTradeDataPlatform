package com.sdp.enterprise.qualification;

/**
 * 自有品牌的归属证明（原型申请表里的选项）。
 */
public enum BrandProofType {

    TRADEMARK_CERTIFICATE("商标注册证"),
    TRADEMARK_LICENSE("商标授权文件"),
    QUALITY_CERTIFICATE("质量证明书或合格证样本");

    private final String label;

    BrandProofType(String label) {
        this.label = label;
    }

    /** 原型里的叫法。 */
    public String label() {
        return label;
    }
}
