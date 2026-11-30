package com.sdp.masterdata.change;

/** 变更单改的是哪一类对象。列表上的“变更类型”取第一个操作的这一项。 */
public enum MasterChangeObject {

    CATEGORY("大类"),
    PRODUCT("品名"),
    COMPAT("品名与材质的合法组合"),
    SPEC_VALUE("标准规格清单与标准取值表"),
    DN_MAP("公称口径与外径对照表"),
    MERGE_GROUP("规格合并组"),
    BAND("分段字典"),
    THEORY_WEIGHT("理论重量表"),
    MATERIAL("材质牌号"),
    MILL("生产厂家"),
    BRAND("品牌");

    private final String label;

    MasterChangeObject(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
