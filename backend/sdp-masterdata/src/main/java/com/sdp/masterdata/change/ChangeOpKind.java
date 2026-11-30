package com.sdp.masterdata.change;

import com.sdp.masterdata.category.CategoryChange;
import com.sdp.masterdata.dimension.DimensionChange;
import com.sdp.masterdata.material.MaterialChange;
import com.sdp.masterdata.mill.MillChange;
import java.util.List;
import java.util.Set;

/**
 * 变更单里一个操作的种类。每一种对应四个模块改动入口的一种改动，字段就是那个改动记录的字段：
 * 品类树 {@link CategoryChange}、统计维度 {@link DimensionChange}、材质 {@link MaterialChange}、厂家与品牌 {@link MillChange}。
 *
 * <p>不在这里的两种：登记候选取值（上传时系统自动登记，不走变更单）；外径匹配容差（它是参数中心的参数，走参数的变更流程）。
 */
public enum ChangeOpKind {

    CATEGORY_CREATE("新增大类", MasterChangeObject.CATEGORY, CategoryChange.CreateCategory.class,
            Set.of(DictType.CATEGORY), List.of("code", "name", "steel", "measureType", "accepted", "targetDepth")),
    CATEGORY_UPDATE("修改大类", MasterChangeObject.CATEGORY, CategoryChange.UpdateCategory.class,
            Set.of(DictType.CATEGORY), List.of("categoryId")),
    CATEGORY_ACCEPTANCE("调整受理范围", MasterChangeObject.CATEGORY, CategoryChange.ChangeAcceptance.class,
            Set.of(DictType.CATEGORY), List.of("acceptedByCode")),
    PRODUCT_CREATE("新增品名", MasterChangeObject.PRODUCT, CategoryChange.CreateProduct.class,
            Set.of(DictType.CATEGORY, DictType.UNITS), List.of("name")),
    PRODUCT_UPDATE("修改品名", MasterChangeObject.PRODUCT, CategoryChange.UpdateProduct.class,
            Set.of(DictType.CATEGORY, DictType.UNITS, DictType.DIMENSION_TEMPLATES), List.of("productId")),
    PRODUCT_MOVE("品名改归别的大类", MasterChangeObject.PRODUCT, CategoryChange.MoveProduct.class,
            Set.of(DictType.CATEGORY), List.of("productId")),
    COMPAT_SAVE("保存品名与材质的合法组合", MasterChangeObject.COMPAT, CategoryChange.SaveCompatRules.class,
            Set.of(DictType.CATEGORY), List.of("productId", "rules")),

    STD_VALUE_ADD("新增标准规格或标准取值", MasterChangeObject.SPEC_VALUE, DimensionChange.AddStdValue.class,
            Set.of(DictType.DIMENSION_VALUES), List.of("productId", "dimId", "value")),
    CANDIDATE_DROP("忽略候选取值", MasterChangeObject.SPEC_VALUE, DimensionChange.DropCandidate.class,
            Set.of(DictType.DIMENSION_VALUES), List.of("valueId")),
    STD_VALUE_STATUS("启用或停用标准规格、标准取值", MasterChangeObject.SPEC_VALUE,
            DimensionChange.SetStdValueStatus.class, Set.of(DictType.DIMENSION_VALUES), List.of("valueId", "enabled")),
    ALIAS_ADD("登记别名或等价写法", MasterChangeObject.SPEC_VALUE, DimensionChange.AddAlias.class,
            Set.of(DictType.DIMENSION_VALUES), List.of("valueId", "aliasText")),
    ALIAS_REMOVE("去掉别名或等价写法", MasterChangeObject.SPEC_VALUE, DimensionChange.RemoveAlias.class,
            Set.of(DictType.DIMENSION_VALUES), List.of("aliasId")),
    DN_ENTRY_ADD("对照表新增公称口径或写法", MasterChangeObject.DN_MAP, DimensionChange.AddDnEntry.class,
            Set.of(DictType.DIMENSION_VALUES), List.of("dnCode", "kind", "text")),
    DN_ENTRY_REMOVE("对照表去掉一行", MasterChangeObject.DN_MAP, DimensionChange.RemoveDnEntry.class,
            Set.of(DictType.DIMENSION_VALUES), List.of("mapId")),
    MERGE_GROUP_SAVE("新建或调整规格合并组", MasterChangeObject.MERGE_GROUP, DimensionChange.SaveMergeGroup.class,
            Set.of(DictType.DIMENSION_VALUES), List.of("family", "members")),
    MERGE_GROUP_DISSOLVE("解散规格合并组", MasterChangeObject.MERGE_GROUP, DimensionChange.DissolveMergeGroup.class,
            Set.of(DictType.DIMENSION_VALUES), List.of("family", "groupId")),
    BAND_PUBLISH("分段字典发布新版本", MasterChangeObject.BAND, DimensionChange.PublishBandScheme.class,
            Set.of(DictType.BANDS), List.of("productId", "dimId", "kind", "bands")),
    THEORY_WEIGHT_SAVE("保存理论重量", MasterChangeObject.THEORY_WEIGHT, DimensionChange.SaveTheoryWeight.class,
            Set.of(DictType.DIMENSION_VALUES), List.of("productId", "modelCode", "kgPerMeter")),

    GRADE_CREATE("新增材质牌号", MasterChangeObject.MATERIAL, MaterialChange.CreateGrade.class,
            Set.of(DictType.MATERIAL), List.of("code")),
    GRADE_UPDATE("修改材质牌号", MasterChangeObject.MATERIAL, MaterialChange.UpdateGrade.class,
            Set.of(DictType.MATERIAL), List.of("gradeId")),
    GRADE_ALIASES("保存材质牌号的别名", MasterChangeObject.MATERIAL, MaterialChange.SaveGradeAliases.class,
            Set.of(DictType.MATERIAL), List.of("gradeId", "aliases")),

    MILL_CREATE("新增生产厂家", MasterChangeObject.MILL, MillChange.CreateMill.class,
            Set.of(DictType.MILL), List.of("name")),
    MILL_UPDATE("修改生产厂家", MasterChangeObject.MILL, MillChange.UpdateMill.class,
            Set.of(DictType.MILL), List.of("millId")),
    BRAND_CREATE("新增品牌", MasterChangeObject.BRAND, MillChange.CreateBrand.class,
            Set.of(DictType.MILL), List.of("millId", "name")),
    BRAND_MATCHING("保存品牌适用的大类和别名", MasterChangeObject.BRAND, MillChange.SaveBrandMatching.class,
            Set.of(DictType.MILL), List.of("brandId")),
    BRAND_UPDATE("修改品牌", MasterChangeObject.BRAND, MillChange.UpdateBrand.class,
            Set.of(DictType.MILL), List.of("brandId")),
    BRAND_LINK("品牌关联到企业", MasterChangeObject.BRAND, MillChange.LinkBrand.class,
            Set.of(DictType.MILL), List.of("brandId", "ownerEnterpriseId")),
    BRAND_UNLINK("品牌解除关联", MasterChangeObject.BRAND, MillChange.UnlinkBrand.class,
            Set.of(DictType.MILL), List.of("brandId"));

    private final String label;
    private final MasterChangeObject object;
    private final Class<?> changeClass;
    private final Set<DictType> dicts;
    private final List<String> required;

    ChangeOpKind(String label, MasterChangeObject object, Class<?> changeClass, Set<DictType> dicts,
            List<String> required) {
        this.label = label;
        this.object = object;
        this.changeClass = changeClass;
        this.dicts = dicts;
        this.required = required;
    }

    public String label() {
        return label;
    }

    public MasterChangeObject object() {
        return object;
    }

    /** 对应的模块改动记录的类型。 */
    public Class<?> changeClass() {
        return changeClass;
    }

    /** 这种操作生效以后，哪几种字典的版本号要往上加。 */
    public Set<DictType> dicts() {
        return dicts;
    }

    /** 必须给的字段。 */
    public List<String> required() {
        return required;
    }

    /** 是不是统计维度、分段与取值表的操作：它们生效时记一条带“历史怎么办”的变更日志。 */
    public boolean dimension() {
        return DimensionChange.class.isAssignableFrom(changeClass);
    }
}
