package com.sdp.enterprise.listing;

import com.sdp.enterprise.admission.DeclaredCategory;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 一版企业画像（DN-03）。企业每确认一次产生一版。
 *
 * @param enterpriseId    企业标识
 * @param version         第几版，从 1 起
 * @param state           状态
 * @param provinceCode    所在地的省级行政区划代码
 * @param cityCode        所在地的地级行政区划代码
 * @param categories      这一版申报的经营大类，主营的排在最前面
 * @param brandCodes      代理品牌的编码
 * @param steelScaleBand  规模档（钢材）；没有申报钢材大类时为 null
 * @param nonSteelBand    规模档（非钢材）申报时那一档的上下界；没有申报非钢材大类时为 null
 * @param coverage        数据覆盖声明
 * @param providesPrice   确认时是否提供价格数据；来源没有接上或只经营非钢材时为 null
 * @param confirmedBy     确认的人
 * @param confirmedByName 确认的人的姓名
 * @param confirmedAt     企业确认的时间
 * @param effectiveAt     成为现行画像的时间；没有生效过时为 null
 */
public record ListingProfile(long enterpriseId, int version, ProfileState state, String provinceCode,
        String cityCode, List<DeclaredCategory> categories, List<String> brandCodes, SteelScaleBand steelScaleBand,
        NonSteelBand nonSteelBand, ListingCoverage coverage, Boolean providesPrice, long confirmedBy,
        String confirmedByName, LocalDateTime confirmedAt, LocalDateTime effectiveAt) {

    public ListingProfile {
        categories = List.copyOf(categories);
        brandCodes = List.copyOf(brandCodes);
    }

    /** 主营大类的编码。 */
    public String mainCategoryCode() {
        return categories.stream().filter(DeclaredCategory::main).map(DeclaredCategory::categoryCode).findFirst()
                .orElseThrow(() -> new IllegalStateException("画像里没有主营大类"));
    }

    public List<String> categoryCodes() {
        return categories.stream().map(DeclaredCategory::categoryCode).toList();
    }

    ListingProfile withState(ProfileState next, LocalDateTime effective) {
        return new ListingProfile(enterpriseId, version, next, provinceCode, cityCode, categories, brandCodes,
                steelScaleBand, nonSteelBand, coverage, providesPrice, confirmedBy, confirmedByName, confirmedAt,
                effective);
    }
}
