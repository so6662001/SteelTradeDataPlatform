package com.sdp.masterdata.material;

/**
 * 一个材质牌号（PRD 05 第 3 节 MATERIAL_GRADE，MD-01、MD-14）。
 *
 * @param gradeId     牌号标识
 * @param code        标准牌号，全平台唯一，建好以后不改（兼容性规则里存的就是这个文字）
 * @param steelFamily 钢种（归并）；没有时为 null
 * @param standard    执行标准；没有时为 null
 * @param gbGrade     国标的对照牌号；没有直接对应时为 null
 * @param astmGrade   美标的对照牌号；没有直接对应时为 null
 * @param jisGrade    日标的对照牌号；没有直接对应时为 null
 * @param enGrade     欧标的对照牌号；没有直接对应时为 null
 * @param status      启用还是停用
 * @param rowVersion  行的版本号，每次变更（包括只改别名）加 1
 */
public record MaterialGrade(long gradeId, String code, String steelFamily, String standard, String gbGrade,
                            String astmGrade, String jisGrade, String enGrade, MaterialStatus status,
                            int rowVersion) {

    public boolean enabled() {
        return status == MaterialStatus.ENABLED;
    }
}
