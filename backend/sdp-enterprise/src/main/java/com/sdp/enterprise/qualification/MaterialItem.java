package com.sdp.enterprise.qualification;

/**
 * 证明材料清单里的一项（原型“材料清单配置”）。
 *
 * @param checkPoint 核对要点
 * @param groupName  同组任选其一的是哪一组；必传的为 null
 * @param rowVersion 行版本号，修改时带上
 */
public record MaterialItem(long itemId, MaterialScope scope, String name, String checkPoint,
        MaterialRequirement requirement, String groupName, boolean enabled, int sortNo, int rowVersion) {

    /** 这一项要不要按大类各交一份。 */
    public boolean perCategory() {
        return scope != MaterialScope.ALL;
    }

    /** 分大类的项适不适用于这种大类（钢材、非钢材）。 */
    public boolean appliesTo(boolean steel) {
        return scope == MaterialScope.STEEL_EACH ? steel : scope == MaterialScope.NON_STEEL_EACH && !steel;
    }
}
