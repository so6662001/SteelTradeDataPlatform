package com.sdp.masterdata.category;

import java.util.List;
import java.util.Map;

/**
 * 品类树的一种改动。一共七种，交给 {@link CategoryChangeService} 校验或者生效。
 *
 * <p>大类的合并和拆分（MD-32）不单列：拆分是“新增大类”加若干个“品名移到别的大类”，
 * 合并是若干个“品名移到别的大类”加“停用原来的大类”，由变更流程把这几个改动放在一张变更单里。
 * 从“其他品名”归口里拆出新品名就是“新增品名”。
 */
public sealed interface CategoryChange {

    /**
     * 新增大类。会同时建好它的“其他品名”归口（MD-15）。
     *
     * @param code        大类编码：大写字母开头，大写字母、数字、下划线，不超过 32 位；建好以后不改
     * @param name        名称，不超过 20 个字
     * @param steel       是不是钢材
     * @param measureType 计量类型；钢材只能按吨位
     * @param accepted    是不是一建好就在受理范围内
     * @param targetDepth 目标标准化深度，2 到 5
     * @param sortNo      排序号；为 null 时排到最后
     */
    record CreateCategory(String code, String name, boolean steel, MeasureType measureType, boolean accepted,
                          int targetDepth, Integer sortNo) implements CategoryChange {
    }

    /**
     * 修改大类：名称、目标深度、排序号、启用或停用。为 null 的不改。编码、是不是钢材、计量类型不能改；
     * 受理与否用 {@link ChangeAcceptance}。
     */
    record UpdateCategory(long categoryId, String name, Integer targetDepth, Integer sortNo, CategoryStatus status)
            implements CategoryChange {
    }

    /**
     * 调整受理范围（MD-16）：哪些大类纳入、哪些移出。
     *
     * @param acceptedByCode 大类编码到“在不在受理范围内”；没有列出的大类不动
     */
    record ChangeAcceptance(Map<String, Boolean> acceptedByCode) implements CategoryChange {

        public ChangeAcceptance {
            acceptedByCode = acceptedByCode == null ? Map.of() : Map.copyOf(acceptedByCode);
        }
    }

    /**
     * 新增标准品名（PG-O07“新增标准品名”）。新品名的标准化深度从 2（品名）起，型材的第二维度先不配置。
     *
     * @param categoryId         所属大类，要是启用的
     * @param name               标准品名，不超过 20 个字，全平台不重名
     * @param referenceProductId 参照品名（同一个大类里的，不能是归口项）：模板、标准数量单位照它的。
     *                           和 templateCode 二选一
     * @param templateCode       不参照时直接给的模板编码
     * @param quantityUnit       标准数量单位。按数量计量的品名要有（没给而有参照品名时用参照品名的），按吨位的不能有
     * @param conversions        可换算的上传单位；可以为 null 或空
     */
    record CreateProduct(long categoryId, String name, Long referenceProductId, String templateCode,
                         String quantityUnit, List<UnitConversion> conversions) implements CategoryChange {

        public CreateProduct {
            conversions = conversions == null ? List.of() : List.copyOf(conversions);
        }
    }

    /**
     * 修改品名。为 null 的不改。归口项不能改。
     *
     * @param name         新的名称
     * @param templateCode 改归到哪个模板。从型材改到别的模板时，第二维度的配置跟着清掉
     * @param quantity     标准数量单位和可换算的上传单位，整个换掉；只有按数量计量的品名能给
     * @param dim2         型材的第二维度；只有归属型材模板的品名能给
     * @param depth        标准化深度：只能比现在高一级
     * @param sortNo       排序号
     * @param status       启用或停用
     */
    record UpdateProduct(long productId, String name, String templateCode, Quantity quantity, Dim2 dim2,
                         Integer depth, Integer sortNo, CategoryStatus status) implements CategoryChange {

        /** 只改一样时用的几个简便写法。 */
        public static UpdateProduct rename(long productId, String name) {
            return new UpdateProduct(productId, name, null, null, null, null, null, null);
        }

        public static UpdateProduct template(long productId, String templateCode) {
            return new UpdateProduct(productId, null, templateCode, null, null, null, null, null);
        }

        public static UpdateProduct quantity(long productId, String unit, List<UnitConversion> conversions) {
            return new UpdateProduct(productId, null, null, new Quantity(unit, conversions), null, null, null, null);
        }

        public static UpdateProduct dim2(long productId, Product.Dim2Type type, Product.KgBasis basis) {
            return new UpdateProduct(productId, null, null, null, new Dim2(type, basis), null, null, null);
        }

        public static UpdateProduct depth(long productId, int depth) {
            return new UpdateProduct(productId, null, null, null, null, depth, null, null);
        }

        public static UpdateProduct status(long productId, CategoryStatus status) {
            return new UpdateProduct(productId, null, null, null, null, null, null, status);
        }
    }

    /**
     * 标准数量单位和可换算的上传单位。
     *
     * @param unit        标准数量单位
     * @param conversions 可换算的上传单位；可以为 null 或空
     */
    record Quantity(String unit, List<UnitConversion> conversions) {

        public Quantity {
            conversions = conversions == null ? List.of() : List.copyOf(conversions);
        }
    }

    /**
     * 型材的第二维度。
     *
     * @param type  公斤段还是负差段
     * @param basis 公斤数的口径；公斤段没给时按每米重量，负差段不能给
     */
    record Dim2(Product.Dim2Type type, Product.KgBasis basis) {
    }

    /**
     * 品名移到别的大类（MD-32：按权限变更管理）。只能移到另一个启用的、计量类型相同的大类；归口项不能移。
     */
    record MoveProduct(long productId, long targetCategoryId) implements CategoryChange {
    }

    /**
     * 保存一个品名的兼容性规则（MD-13），整个换掉。归口项没有兼容性规则。
     */
    record SaveCompatRules(long productId, List<CompatSpec> rules) implements CategoryChange {

        public SaveCompatRules {
            rules = rules == null ? List.of() : List.copyOf(rules);
        }
    }

    /**
     * 要保存的一条兼容性规则。
     *
     * @param materialCode 材质的标准牌号
     * @param verdict      合法还是不合法
     * @param specRange    规格取值范围的说明；可以为 null
     * @param handling     不符合时的处理：合法组合只能是 NONE，不合法组合不能是 NONE
     */
    record CompatSpec(String materialCode, CompatRule.Verdict verdict, String specRange,
                      CompatRule.Handling handling) {
    }
}
