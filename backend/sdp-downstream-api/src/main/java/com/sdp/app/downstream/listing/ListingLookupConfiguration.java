package com.sdp.app.downstream.listing;

import com.sdp.enterprise.listing.ListingRegionLookup;
import com.sdp.masterdata.region.RegionDirectory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 画像里的所在地从哪里来：配置项 {@code sdp.enterprise.listing.region-source}。
 * <ul>
 *   <li>{@code masterdata}（默认）：问行政区划字典；</li>
 *   <li>{@code prototype}：不登记这个 Bean，企业模块退回它自带的那份照原型抄的固定清单，只给测试和演示用。</li>
 * </ul>
 */
@Configuration(proxyBeanMethods = false)
class ListingLookupConfiguration {

    static final String REGION_SOURCE_PROPERTY = "sdp.enterprise.listing.region-source";

    @Bean
    @ConditionalOnProperty(name = REGION_SOURCE_PROPERTY, havingValue = "masterdata", matchIfMissing = true)
    ListingRegionLookup listingRegionLookup(ObjectProvider<RegionDirectory> directory) {
        return new RegionDirectoryListingLookup(directory);
    }
}
