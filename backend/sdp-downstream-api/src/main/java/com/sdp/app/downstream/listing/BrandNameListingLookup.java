package com.sdp.app.downstream.listing;

import com.sdp.common.paging.KeysetPage;
import com.sdp.enterprise.listing.ListingBrandLookup;
import com.sdp.masterdata.mill.Brand;
import com.sdp.masterdata.mill.BrandNameQueries;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;

/**
 * 画像里的代理品牌问品牌字典（主数据的“生产厂家与品牌”）。品牌的编码就是品牌标识的十进制写法。
 *
 * <p>标准值“无品牌”不是可以代理的品牌：不在可选项里，按编码也查不到。停用的品牌查得到（已经选了它的画像还要显示名称），
 * 但不在可选项里，新提交的画像也不能选它。
 */
final class BrandNameListingLookup implements ListingBrandLookup {

    /** 可选项最多列多少个品牌。字典比这个还大时只列前面这些（按品牌标识），并记一条告警。 */
    static final int MAX_OPTIONS = 5000;

    private static final Logger log = LoggerFactory.getLogger(BrandNameListingLookup.class);

    private final ObjectProvider<BrandNameQueries> brands;

    BrandNameListingLookup(ObjectProvider<BrandNameQueries> brands) {
        this.brands = brands;
    }

    @Override
    public Map<String, BrandFacts> lookup(Collection<String> brandCodes) {
        Set<Long> brandIds = new LinkedHashSet<>();
        for (String code : brandCodes) {
            Long brandId = idOf(code);
            if (brandId != null) {
                brandIds.add(brandId);
            }
        }
        Map<String, BrandFacts> found = new LinkedHashMap<>();
        if (brandIds.isEmpty()) {
            return found;
        }
        List<Long> ids = new ArrayList<>(brandIds);
        for (int from = 0; from < ids.size(); from += BrandNameQueries.MAX_BATCH) {
            brands.getObject().find(ids.subList(from, Math.min(ids.size(), from + BrandNameQueries.MAX_BATCH)))
                    .values().stream().filter(brand -> !brand.standardValue())
                    .forEach(brand -> found.put(codeOf(brand), factsOf(brand)));
        }
        return found;
    }

    @Override
    public List<BrandFacts> options() {
        List<BrandFacts> options = new ArrayList<>();
        String cursor = null;
        do {
            KeysetPage<Brand> page = brands.getObject().page(cursor, BrandNameQueries.MAX_BATCH);
            for (Brand brand : page.items()) {
                if (brand.enabled() && !brand.standardValue()) {
                    if (options.size() == MAX_OPTIONS) {
                        log.warn("品牌字典里启用的品牌超过 {} 个，画像的可选品牌只列了前面这些", MAX_OPTIONS);
                        return options;
                    }
                    options.add(factsOf(brand));
                }
            }
            cursor = page.nextCursor();
        } while (cursor != null);
        return options;
    }

    private static BrandFacts factsOf(Brand brand) {
        return new BrandFacts(codeOf(brand), brand.name(), brand.enabled());
    }

    private static String codeOf(Brand brand) {
        return Long.toString(brand.brandId());
    }

    /** 编码不是品牌标识的写法（不是纯数字、太长、前面有多余的 0）就是不存在。 */
    private static Long idOf(String code) {
        if (code == null || !code.matches("[1-9][0-9]{0,17}")) {
            return null;
        }
        return Long.parseLong(code);
    }
}
