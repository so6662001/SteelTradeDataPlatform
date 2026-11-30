package com.sdp.app.downstream.listing;

import com.sdp.enterprise.listing.ListingBrandLookup;
import com.sdp.enterprise.listing.ListingRegionLookup;
import com.sdp.enterprise.listing.TargetOverlapLookup;
import com.sdp.enterprise.qualification.QualificationScopeQueries;
import com.sdp.masterdata.mill.BrandNameQueries;
import com.sdp.masterdata.region.RegionDirectory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 上架和画像要问别的模块的几件事在这里接上（企业模块和主数据模块互相不依赖，接线只能放在应用里）。
 * <ul>
 *   <li>画像里的所在地：配置项 {@code sdp.enterprise.listing.region-source}。{@code masterdata}（默认）问行政区划字典；
 *       {@code prototype} 不登记这个 Bean，企业模块退回它自带的那份照原型抄的固定清单，只给测试和演示用。</li>
 *   <li>画像里的代理品牌：配置项 {@code sdp.enterprise.listing.brand-source}。{@code masterdata}（默认）问品牌字典；
 *       {@code none} 不登记这个 Bean，没有可选的品牌。</li>
 *   <li>指定厂家时的大类重合提示：配置项 {@code sdp.enterprise.listing.overlap-source}。{@code qualification}（默认）
 *       问厂家资格；{@code none} 不登记这个 Bean，不提示。</li>
 * </ul>
 */
@Configuration(proxyBeanMethods = false)
class ListingLookupConfiguration {

    static final String REGION_SOURCE_PROPERTY = "sdp.enterprise.listing.region-source";
    static final String BRAND_SOURCE_PROPERTY = "sdp.enterprise.listing.brand-source";
    static final String OVERLAP_SOURCE_PROPERTY = "sdp.enterprise.listing.overlap-source";

    @Bean
    @ConditionalOnProperty(name = REGION_SOURCE_PROPERTY, havingValue = "masterdata", matchIfMissing = true)
    ListingRegionLookup listingRegionLookup(ObjectProvider<RegionDirectory> directory) {
        return new RegionDirectoryListingLookup(directory);
    }

    @Bean
    @ConditionalOnProperty(name = BRAND_SOURCE_PROPERTY, havingValue = "masterdata", matchIfMissing = true)
    ListingBrandLookup listingBrandLookup(ObjectProvider<BrandNameQueries> brands) {
        return new BrandNameListingLookup(brands);
    }

    @Bean
    @ConditionalOnProperty(name = OVERLAP_SOURCE_PROPERTY, havingValue = "qualification", matchIfMissing = true)
    TargetOverlapLookup listingTargetOverlapLookup(ObjectProvider<QualificationScopeQueries> qualifications) {
        return new QualificationTargetOverlapLookup(qualifications);
    }
}
