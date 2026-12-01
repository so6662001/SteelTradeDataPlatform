package com.sdp.access.rule;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Map;

/**
 * 上传来的一行里，判定上传条件要看的那些内容。由上传接口在解析、对上标准值以后填；对不上、没有传的填 null。
 *
 * <p>编码都用字典下发给 ERP 的那一套（规则里存的也是它们）：大类编码、品名标识的文字、标准牌号、品牌标识的文字、
 * 6 位行政区划代码；仓库是 ERP 自己的仓库编码；客户类型是上传报文里的写法（终端、贸易商）。
 *
 * @param bizDate             业务日期
 * @param categoryCode        标准大类编码；品名没对上标准品名时为 null
 * @param productCode         标准品名标识的文字
 * @param materialCode        标准牌号
 * @param millCode            品牌标识的文字
 * @param warehouseCode       ERP 的仓库编码
 * @param warehouseRegionCode 仓库所在地的行政区划代码（报文里带的，或者由仓库映射得出的）
 * @param destRegionCode      流向地的行政区划代码；选填，没传为 null
 * @param customerType        客户类型；选填，没传为 null
 * @param measureType         计量类型：TONNAGE 按吨位（钢材）、QUANTITY 按数量（非钢材）；由品名的主数据决定，品名没对上时为 null
 * @param template            品名的统计维度模板编码（CONSTRUCTION、PLATE、PIPE、SECTION、OTHER）；品名没对上时为 null
 * @param secondDim           型材品名配置的第二维度（KG_BAND、NEG_BAND）；不是型材或者没对上时为 null
 * @param weight              这一行的吨位；日汇总记录是汇总后的，不是单笔的
 * @param quantity            这一行的数量
 * @param specValues          规格类维度的原始值（直径、厚度、宽度、壁厚、负差、公斤数），只放读得出来的
 */
public record UploadRuleRow(LocalDate bizDate, String categoryCode, String productCode, String materialCode,
                            String millCode, String warehouseCode, String warehouseRegionCode, String destRegionCode,
                            String customerType, String measureType, String template, String secondDim,
                            BigDecimal weight, BigDecimal quantity, Map<UploadRuleDim, BigDecimal> specValues) {

    public UploadRuleRow {
        specValues = specValues == null ? Map.of() : Map.copyOf(specValues);
    }
}
