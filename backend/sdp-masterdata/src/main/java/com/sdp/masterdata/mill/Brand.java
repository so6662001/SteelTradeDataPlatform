package com.sdp.masterdata.mill;

import com.sdp.masterdata.material.MaterialStatus;

/**
 * 一个品牌（MD-31，PRD 05 第 3 节 BRAND）。适用的大类和别名不在这里，见 {@link BrandView}。
 *
 * @param brandId           品牌标识
 * @param millId            所属的生产厂家；标准值“无品牌”为 null
 * @param name              品牌名称，建好以后不改
 * @param standardValue     是不是标准值“无品牌”
 * @param ownerEnterpriseId 登记在哪家企业名下（货袋子的企业标识）；没有关联时为 null
 * @param ownerBasis        归属依据（商标注册号或授权文件）；没有关联时为 null
 * @param linkNote          没有关联的说明；已经关联或者没有说明时为 null
 * @param status            启用还是停用
 * @param rowVersion        行的版本号，每次变更（包括只改别名、适用的大类）加 1
 */
public record Brand(long brandId, Long millId, String name, boolean standardValue, Long ownerEnterpriseId,
                    String ownerBasis, String linkNote, MaterialStatus status, int rowVersion) {

    /** 标准值“无品牌”的名称（MD-31 第 5 点）。 */
    public static final String NO_BRAND_NAME = "无品牌";

    public boolean enabled() {
        return status == MaterialStatus.ENABLED;
    }

    public boolean linked() {
        return ownerEnterpriseId != null;
    }
}
