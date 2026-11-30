package com.sdp.masterdata.change;

import java.util.Arrays;
import java.util.Optional;

/** 字典接口（GET /openapi/v1/dicts/{type}）的九种字典。code 就是地址里的类型，也是 md_dict_version 的主键。 */
public enum DictType {

    CATEGORY("category", "品类字典"),
    MATERIAL("material", "材质字典"),
    MILL("mill", "生产厂家与品牌字典"),
    REGION("region", "地区字典"),
    ENUM("enum", "枚举字典"),
    DIMENSION_TEMPLATES("dimension-templates", "统计维度模板"),
    BANDS("bands", "分段字典"),
    UNITS("units", "数量单位字典"),
    DIMENSION_VALUES("dimension-values", "标准规格清单与标准取值表");

    private final String code;
    private final String label;

    DictType(String code, String label) {
        this.code = code;
        this.label = label;
    }

    public String code() {
        return code;
    }

    public String label() {
        return label;
    }

    public static Optional<DictType> ofCode(String code) {
        return Arrays.stream(values()).filter(type -> type.code.equals(code)).findFirst();
    }
}
