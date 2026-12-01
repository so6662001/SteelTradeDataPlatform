package com.sdp.enterprise.scope;

/**
 * 变更单的类型。SM-02 的来源里还有到期、撤销、集团关联变化、品类树调整，这一批只做厂家增加、减少资格大类这两种
 * （backend/README.md“可见范围变更”一节写了另外四种现在各由什么管）。
 */
public enum ScopeChangeType {

    ADD("增加资格大类"),
    REDUCE("减少资格大类");

    private final String label;

    ScopeChangeType(String label) {
        this.label = label;
    }

    /** 原型里的叫法。 */
    public String label() {
        return label;
    }
}
