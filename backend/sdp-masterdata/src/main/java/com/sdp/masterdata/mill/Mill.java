package com.sdp.masterdata.mill;

/**
 * 一个生产厂家（需求 10.2“生产厂家与品牌”）：货物的生产方，品牌“所属的生产厂家”。
 * 它不等于平台上的企业：入驻没有、对应哪家企业，记在它名下每个品牌的归属上（{@link Brand#ownerEnterpriseId()}）。
 *
 * @param millId     生产厂家标识
 * @param name       标准名，归一以后全平台不重复
 * @param groupName  所属集团，给人看的文字；没有时为 null
 * @param rowVersion 行的版本号，每次变更加 1
 */
public record Mill(long millId, String name, String groupName, int rowVersion) {
}
