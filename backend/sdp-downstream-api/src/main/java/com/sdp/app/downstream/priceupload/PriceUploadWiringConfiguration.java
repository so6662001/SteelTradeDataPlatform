package com.sdp.app.downstream.priceupload;

import com.sdp.access.price.PriceScopeCatalog;
import com.sdp.access.price.PriceUploadEligibility;
import com.sdp.access.price.PriceUploadReader;
import com.sdp.access.price.PriceUploadStatus;
import com.sdp.enterprise.admission.OnboardingProgressService;
import com.sdp.enterprise.listing.PriceUploadLookup;
import com.sdp.masterdata.category.CategoryDirectory;
import com.sdp.masterdata.category.CategoryDirectory.CategoryFacts;
import com.sdp.masterdata.mill.BrandNameQueries;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 把价格上传（sdp-access 的 com.sdp.access.price）和主数据模块、企业模块接起来。价格上传模块不依赖这两个模块，
 * 联动的三件事在这个应用里做：
 * <ul>
 *   <li>这家企业是不是只经营非钢材，问企业模块的准入申请（US-D04：只经营非钢材的企业没有价格上传设置）；</li>
 *   <li>范围里的大类、品牌问主数据认不认得：大类要是启用、在受理范围内的钢材大类（非钢材的价格本来就丢弃，放进范围没有意义）；
 *       品牌要在品牌字典里。品名核对不了（这个应用的数据库账号读不到品名表，T-M2-05 没有为这个加授权），
 *       仓库是 ERP 自己的编码，平台没有清单，这两个维度只核对写法；</li>
 *   <li>挂牌画像里的“是否提供价格数据”跟着价格上传开关走（DN-03，T-M1-11 留的 {@link PriceUploadLookup}）：
 *       开着而且参与对上游的聚合披露才算提供；关着、或者只用于自查与对标的不算。</li>
 * </ul>
 * 入驻步骤“上传设置”什么时候算完成还没有定（OQ-219），这里不标。
 *
 * <p>企业模块、主数据模块的服务用到时才取：这样这几个 Bean 不要求那两个模块先装配好。
 */
@Configuration(proxyBeanMethods = false)
class PriceUploadWiringConfiguration {

    @Bean
    PriceUploadEligibility priceUploadEligibility(ObjectProvider<OnboardingProgressService> onboarding) {
        return enterpriseId -> !onboarding.getObject().of(enterpriseId).nonSteelOnly();
    }

    @Bean
    PriceScopeCatalog priceScopeCatalog(ObjectProvider<CategoryDirectory> categories,
            ObjectProvider<BrandNameQueries> brands) {
        return (dimension, values) -> switch (dimension) {
            case CATEGORY -> unknownCategories(categories.getObject(), values);
            case MILL -> unknownBrands(brands.getObject(), values);
        };
    }

    @Bean
    PriceUploadLookup listingPriceUploadLookup(ObjectProvider<PriceUploadReader> reader) {
        return enterpriseId -> Optional.of(
                reader.getObject().settingOf(enterpriseId).status() == PriceUploadStatus.ON_SHARE);
    }

    private static Set<String> unknownCategories(CategoryDirectory directory, Collection<String> codes) {
        Set<String> unknown = new LinkedHashSet<>(codes);
        if (!codes.isEmpty()) {
            Map<String, CategoryFacts> found = directory.lookup(codes);
            found.forEach((code, category) -> {
                if (category.usable() && category.steel()) {
                    unknown.remove(code);
                }
            });
        }
        return unknown;
    }

    private static Set<String> unknownBrands(BrandNameQueries queries, Collection<String> codes) {
        Set<String> unknown = new LinkedHashSet<>(codes);
        List<Long> ids = new ArrayList<>();
        for (String code : codes) {
            // 写法由 PriceScope 核对过了：正整数的规范写法，最多 19 位；超出范围的当作不认得
            try {
                ids.add(Long.valueOf(code));
            } catch (NumberFormatException e) {
                continue;
            }
        }
        for (int from = 0; from < ids.size(); from += BrandNameQueries.MAX_BATCH) {
            queries.find(ids.subList(from, Math.min(ids.size(), from + BrandNameQueries.MAX_BATCH)))
                    .keySet().forEach(brandId -> unknown.remove(String.valueOf(brandId)));
        }
        return unknown;
    }
}
