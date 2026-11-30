package com.sdp.enterprise.qualification;

/**
 * 暂停、撤销资格的原因（原型“暂停资格、撤销资格”弹窗里的选项）。
 */
public enum SuspendReason {

    MATERIAL_EXPIRED("材料过期"),
    PRODUCTION_STOPPED("已停产"),
    FALSE_DECLARATION("申报不实"),
    SCOPE_CHANGED("经营范围变更不再生产"),
    OTHER("其他");

    private final String label;

    SuspendReason(String label) {
        this.label = label;
    }

    /** 原型里的叫法。 */
    public String label() {
        return label;
    }
}
