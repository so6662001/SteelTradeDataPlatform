package com.sdp.enterprise.listing;

import com.sdp.enterprise.admission.DeclaredCategory;
import java.util.List;

/**
 * 企业填的画像。企业、确认人不在里面，取登录态；“是否提供价格数据”也不在里面，跟着价格上传开关走。
 *
 * @param cityCode       所在地，地级的行政区划代码
 * @param categories     经营大类，至少一个，正好一个主营；只能是启用且在受理范围内的
 * @param brandCodes     代理品牌，可以没有
 * @param steelScaleBand 规模档（钢材）：申报了钢材大类必填，没有申报不能填
 * @param nonSteelBand   规模档（非钢材）：申报了非钢材大类必填，没有申报不能填；上下界要和现行的某一档一样
 * @param coverage       数据覆盖声明
 */
public record ProfileSubmission(String cityCode, List<DeclaredCategory> categories, List<String> brandCodes,
        SteelScaleBand steelScaleBand, NonSteelBand nonSteelBand, ListingCoverage coverage) {

    public ProfileSubmission {
        categories = categories == null ? List.of() : List.copyOf(categories);
        brandCodes = brandCodes == null ? List.of() : List.copyOf(brandCodes);
    }
}
