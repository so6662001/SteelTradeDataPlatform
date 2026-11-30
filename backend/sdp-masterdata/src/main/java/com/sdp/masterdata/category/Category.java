package com.sdp.masterdata.category;

/**
 * 一个大类（PRD 05 第 3 节 CATEGORY）。大类是权限边界（MD-32）。
 *
 * @param categoryId  大类标识
 * @param code        大类编码，给别的模块引用用，建好以后不改
 * @param name        名称
 * @param steel       是不是钢材。非钢材按产品门类各自是一个大类
 * @param measureType 计量类型，建好以后不改；钢材只能按吨位
 * @param accepted    在不在平台的受理范围内
 * @param targetDepth 目标标准化深度，2 到 5
 * @param sortNo      排序号
 * @param status      启用还是停用
 * @param rowVersion  行的版本号，每次变更加 1
 */
public record Category(long categoryId, String code, String name, boolean steel, MeasureType measureType,
                       boolean accepted, int targetDepth, int sortNo, CategoryStatus status, int rowVersion) {

    public boolean enabled() {
        return status == CategoryStatus.ENABLED;
    }
}
