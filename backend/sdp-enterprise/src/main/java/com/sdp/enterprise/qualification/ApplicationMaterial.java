package com.sdp.enterprise.qualification;

/**
 * 一份申请某一次提交用到的一份证明材料：对应材料清单的哪一项、（分大类的项）哪个大类，初审核对的结论。
 *
 * @param categoryCode 分大类的清单项对应的资格大类；不分大类的为 null
 * @param verdict      初审核对的结论；还没有核对为 null
 */
public record ApplicationMaterial(QualificationMaterial material, long itemId, String categoryCode,
        MaterialVerdict verdict) {

    public long materialId() {
        return material.materialId();
    }
}
