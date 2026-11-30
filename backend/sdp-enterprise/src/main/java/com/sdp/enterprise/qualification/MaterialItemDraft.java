package com.sdp.enterprise.qualification;

/**
 * 运营填的一项证明材料（原型“材料清单配置”的增加、编辑）。
 *
 * @param checkPoint 核对要点，可以不填
 * @param groupName  同组任选其一的是哪一组；必传的不用给
 * @param enabled    启用没有；不给按启用
 * @param sortNo     显示的顺序；不给：新增的排在最后，编辑的不变
 */
public record MaterialItemDraft(MaterialScope scope, String name, String checkPoint, MaterialRequirement requirement,
        String groupName, Boolean enabled, Integer sortNo) {
}
